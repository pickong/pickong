package com.pickong.placeimport.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.TestcontainersConfiguration;
import com.pickong.place.application.dto.PlaceSearchItem;
import com.pickong.place.application.port.in.PlaceSearchUseCase;
import com.pickong.placeimport.application.dto.GeocodeResult;
import com.pickong.placeimport.application.dto.ImportCandidate;
import com.pickong.placeimport.application.dto.ImportPlace;
import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * 링크 가져오기 매칭 문제를 실제 DB에서 확인합니다. 고친 문제는 올바른 결과를 기대합니다. 이름이 <b>[미해결]</b>로 시작하는
 * 테스트는 지금의 잘못된 결과를 기대값으로 적은 것이라 통과하면 "문제가 아직 있다"는 뜻이고, 고칠 때 "올바른 결과"로 바꿉니다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class PlaceMatchKnownIssuesTest {

    @Autowired
    PlaceSearchUseCase places;

    @Autowired
    JdbcTemplate jdbc;

    /** 다른 테스트의 장소와 섞이지 않는 상호 */
    private final String brand = "재현" + UUID.randomUUID().toString().substring(0, 6);

    @Test
    @DisplayName("같은 구 · 같은 길의 다른 지점(번호 508 ↔ 88)은 확인 필요")
    void anotherBranchOnTheSameRoadNeedsReview() {
        insert(brand + " 포이", "서울특별시 강남구 논현로 88");

        ImportCandidate result = match(brand, "서울 강남구 논현로 508", null);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternatives()).extracting(ImportPlace::address).containsExactly("서울특별시 강남구 논현로 88");
    }

    @Test
    @DisplayName("이름이 같은 지점이 20곳을 넘어 이름 검색에서 빠져도, 같은 건물에서 찾아 확정")
    void findsTheBranchInTheBuilding() {
        for (int i = 1; i <= ImportCandidateMatcher.SEARCH_LIMIT; i++) {
            insert(brand + i + "호점", "부산광역시 해운대구 해운대로 " + i);
        }
        insert(brand + " 이름이 긴 지점", "서울특별시 성동구 연무장길 12");

        ImportCandidate result = match(brand, "서울 성동구 연무장길 12", null);

        assertThat(places.searchByName(brand, ImportCandidateMatcher.SEARCH_LIMIT))
                .extracting(PlaceSearchItem::name).doesNotContain(brand + " 이름이 긴 지점");
        assertThat(result.matchedPlace().name()).isEqualTo(brand + " 이름이 긴 지점");
    }

    @ParameterizedTest(name = "{0} ↔ {1}")
    @CsvSource({
            "서울 강남구 테헤란로 4,      서울특별시 강남구 테헤란로4길 12",
            "서울 성동구 연무장길 12-3,   서울특별시 성동구 연무장길 123",
            "대전 중구 중앙로 12,         대전광역시 서구 둔산중앙로 12",
            "부산 중구 중앙대로 10,       대구광역시 중구 중앙대로 10",
    })
    @DisplayName("글자가 일부 겹치는 다른 주소는 같은 주소로 보지 않음")
    void overlappingAddressTextNeedsReview(String extracted, String stored) {
        insert(brand, stored);

        ImportCandidate result = match(brand, extracted, null);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.confidence()).isLessThan(1.0);
    }

    @Test
    @DisplayName("[미해결] 이름이 같은 한 곳인데 동네 이름을 알면 모를 때보다 일치도가 낮음(0.8 → 0.64). 올바른 결과: 동네를 알아도 낮아지지 않음")
    void knowingTheNeighborhoodLowersTheScore() {
        insert(brand, "서울특별시 성동구 연무장길 12");

        assertThat(match(brand, null, null).confidence()).isEqualTo(0.8);
        assertThat(match(brand, null, "성수동").confidence()).isEqualTo(0.64);
    }

    @Test
    @DisplayName("이름에 부호가 끼어도 같은 건물에서 이름이 같은 곳을 찾아 확정")
    void punctuationInTheName() {
        insert(brand, "서울특별시 성동구 연무장길 12");

        ImportCandidate result = match(brand.substring(0, 3) + "·" + brand.substring(3), "서울 성동구 연무장길 12", null);

        assertThat(result.matchedPlace().name()).isEqualTo(brand);
    }

    @Test
    @DisplayName("이름만 있으면 한 곳뿐이어도 확인 필요")
    void nameOnlyNeedsReview() {
        insert(brand, "서울특별시 성동구 연무장길 12");

        assertThat(match(brand, null, null).needsReview()).isTrue();
    }

    @Test
    @DisplayName("같은 건물이어도 이름만 포함되는 다른 가게 · 비공개 · 지운 장소는 확정하지 않음")
    void otherPlacesInTheBuilding() {
        insert(brand + "하우스", "서울특별시 성동구 연무장길 12");
        insert(brand, "서울특별시 성동구 연무장길 12");
        jdbc.update("UPDATE places SET deleted_at = now() WHERE name = ?", brand);

        ImportCandidate result = match(brand, "서울 성동구 연무장길 12", null);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternatives()).extracting(ImportPlace::name).containsExactly(brand + "하우스");
    }

    private ImportCandidate match(String name, String address, String region) {
        return new ImportCandidateMatcher(places, a -> GeocodeResult.of(GeocodeResult.Status.NOT_FOUND))
                .match(List.of(new ExtractedCandidate(name, address, region, null))).get(0);
    }

    /** 지역(region)은 운영처럼 트리거가 좌표로 채웁니다(서울특별시 성동구). */
    private void insert(String name, String address) {
        jdbc.update("""
                INSERT INTO places (name, address, category, source_type, visibility, location)
                VALUES (?, ?, 'CAFE', 'SYSTEM', 'PUBLIC', ST_SetSRID(ST_MakePoint(127.0561, 37.5446), 4326)::geography)
                """, name, address);
    }
}

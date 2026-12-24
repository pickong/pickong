package com.pickong.placeimport.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.TestcontainersConfiguration;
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
 * 링크 가져오기 매칭의 <b>알려진 문제를 재현</b>합니다. 지금의 잘못된 결과를 그대로 기대값으로 적었으므로, 통과하는 것은
 * "문제가 아직 있다"는 뜻입니다. 매칭을 고치는 PR에서 기대값을 올바른 결과(각 테스트의 "올바른 결과")로 바꿉니다.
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
    @DisplayName("같은 구 · 같은 길의 다른 지점(번호 508 ↔ 88)을 자동 확정함. 올바른 결과: 확인 필요")
    void confirmsAnotherBranchOnTheSameRoad() {
        insert(brand + " 포이", "서울특별시 강남구 논현로 88");

        ImportCandidate result = match(brand, "서울 강남구 논현로 508", null);

        assertThat(result.needsReview()).isFalse();
        assertThat(result.matchedPlace().address()).isEqualTo("서울특별시 강남구 논현로 88");
    }

    @Test
    @DisplayName("지점이 20곳을 넘으면 주소가 정확해도 정답이 후보에 없음. 올바른 결과: 정답 확정")
    void answerIsCutByTheSearchLimit() {
        for (int i = 1; i <= ImportCandidateMatcher.SEARCH_LIMIT; i++) {
            insert(brand + i, "부산광역시 해운대구 해운대로 " + i);
        }
        insert(brand + " 이름이 긴 지점", "서울특별시 성동구 연무장길 12");

        ImportCandidate result = match(brand, "서울 성동구 연무장길 12", null);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternatives()).extracting(ImportPlace::name).doesNotContain(brand + " 이름이 긴 지점");
    }

    @ParameterizedTest(name = "{0} ↔ {1}")
    @CsvSource({
            "서울 강남구 테헤란로 4,      서울특별시 강남구 테헤란로4길 12",
            "서울 성동구 연무장길 12-3,   서울특별시 성동구 연무장길 123",
            "대전 중구 중앙로 12,         대전광역시 서구 둔산중앙로 12",
            "부산 중구 중앙대로 10,       대구광역시 중구 중앙대로 10",
    })
    @DisplayName("다른 주소를 완전히 같은 주소(일치도 1)로 봄. 올바른 결과: 확인 필요")
    void treatsDifferentAddressesAsEqual(String extracted, String stored) {
        insert(brand, stored);

        ImportCandidate result = match(brand, extracted, null);

        assertThat(result.needsReview()).isFalse();
        assertThat(result.confidence()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("이름이 같은 한 곳인데 동네 이름을 알면 모를 때보다 일치도가 낮음(0.8 → 0.64). 올바른 결과: 동네를 알아도 낮아지지 않음")
    void knowingTheNeighborhoodLowersTheScore() {
        insert(brand, "서울특별시 성동구 연무장길 12");

        assertThat(match(brand, null, null).confidence()).isEqualTo(0.8);
        assertThat(match(brand, null, "성수동").confidence()).isEqualTo(0.64);
    }

    @Test
    @DisplayName("이름에 부호가 끼면 주소가 정확해도 후보를 못 찾음. 올바른 결과: 정답 확정")
    void punctuationHidesTheAnswer() {
        insert(brand, "서울특별시 성동구 연무장길 12");

        ImportCandidate result = match(brand.substring(0, 3) + "·" + brand.substring(3), "서울 성동구 연무장길 12", null);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternatives()).isEmpty();
    }

    @Test
    @DisplayName("이름만 있고 한 곳뿐이면 위치 근거 없이 자동 확정함. 올바른 결과(2026-12-24 결정): 확인 필요")
    void confirmsByNameOnly() {
        insert(brand, "서울특별시 성동구 연무장길 12");

        assertThat(match(brand, null, null).needsReview()).isFalse();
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

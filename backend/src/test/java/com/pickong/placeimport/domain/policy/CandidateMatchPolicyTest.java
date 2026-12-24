package com.pickong.placeimport.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import com.pickong.placeimport.domain.vo.MatchResult;
import com.pickong.placeimport.domain.vo.PlaceOption;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CandidateMatchPolicyTest {

    private static final PlaceOption ONYU = new PlaceOption("onyu", "카페 온유", "서울특별시 성동구 연무장길 12", "성수동");
    private static final PlaceOption ONYU_120 = new PlaceOption("onyu120", "카페온유", "서울특별시 성동구 연무장길 120", null);
    private static final PlaceOption STARBUCKS_SEONGSU =
            new PlaceOption("sb1", "스타벅스", "서울특별시 성동구 아차산로 100", "성수동");
    private static final PlaceOption STARBUCKS_GANGNAM =
            new PlaceOption("sb2", "스타벅스", "서울특별시 강남구 테헤란로 1", "역삼동");

    @Test
    @DisplayName("이름 · 도로명 + 건물 번호가 같으면 확인됨 (일치도 1)")
    void exactAddress() {
        MatchResult result = match(candidate("카페온유", "서울 성동구 연무장길 12", null), ONYU, ONYU_120);

        assertThat(result.matchedId()).isEqualTo("onyu");
        assertThat(result.needsReview()).isFalse();
        assertThat(result.confidence()).isEqualTo(1.0);
        assertThat(result.alternativeIds()).containsExactly("onyu120");
    }

    @Test
    @DisplayName("건물 번호 12가 120 안에서 걸리지 않음")
    void numberBoundary() {
        assertThat(CandidateMatchPolicy.locationScore(candidate("카페온유", "서울 성동구 연무장길 12", null), ONYU_120))
                .isLessThan(1.0);
    }

    @Test
    @DisplayName("이름이 같은 곳이 하나뿐이어도 위치 정보가 없으면 확인 필요 + 비슷한 장소")
    void nameOnlySingle() {
        MatchResult result = match(candidate("카페 온유", null, null), ONYU);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternativeIds()).containsExactly("onyu");
        assertThat(result.confidence()).isEqualTo(0.8);
    }

    @Test
    @DisplayName("이름이 같아도 같은 길의 다른 건물이면 확인 필요")
    void anotherBuildingOnTheSameRoad() {
        MatchResult result = match(candidate("카페온유", "서울 성동구 연무장길 12", null), ONYU_120);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternativeIds()).containsExactly("onyu120");
    }

    @ParameterizedTest
    @ValueSource(strings = {"서울 성동구", "서울 성동구 연무장길", "서울 성동구 성수동2가 300-1", "연무장길 12"})
    @DisplayName("건물을 비교할 수 없는 주소(시군구 · 도로명까지, 지번, 지역 없는 도로명)면 확인 필요")
    void incomparableAddress(String address) {
        MatchResult result = match(candidate("카페 온유", address, null), ONYU);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternativeIds()).containsExactly("onyu");
    }

    @Test
    @DisplayName("우리 장소에 주소가 없으면 확인 필요")
    void placeWithoutAddress() {
        PlaceOption place = new PlaceOption("p", "카페 온유", null, "성수동");

        assertThat(match(candidate("카페 온유", "서울 성동구 연무장길 12", null), place).needsReview()).isTrue();
    }

    @Test
    @DisplayName("이름이 같은 체인점이 여러 곳이고 위치를 알 수 없으면 확인 필요 + 비슷한 장소")
    void chainAmbiguous() {
        MatchResult result = match(candidate("스타벅스", null, null), STARBUCKS_SEONGSU, STARBUCKS_GANGNAM);

        assertThat(result.matchedId()).isNull();
        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternativeIds()).containsExactlyInAnyOrder("sb1", "sb2");
    }

    @Test
    @DisplayName("동네 이름만 맞으면 확인 필요. 그 동네의 장소를 맨 앞에 보여 줌")
    void chainWithRegion() {
        MatchResult result = match(candidate("스타벅스", null, "성수동"), STARBUCKS_GANGNAM, STARBUCKS_SEONGSU);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternativeIds()).containsExactly("sb1", "sb2");
    }

    @Test
    @DisplayName("동네 이름은 1가 · 숫자 동도 같은 동네로 봄 (성수동 ↔ 성수1가1동)")
    void regionStem() {
        PlaceOption place = new PlaceOption("p", "모모", "서울특별시 성동구 서울숲길 1", "성수1가1동");
        assertThat(CandidateMatchPolicy.locationScore(candidate("모모", null, "성수동"), place)).isEqualTo(0.8);
    }

    @Test
    @DisplayName("주소의 구 · 동이 하나도 안 겹치면 이름이 같아도 확인 필요")
    void addressConflict() {
        MatchResult result = match(candidate("카페 온유", "부산 해운대구 우동 1", null), ONYU);

        assertThat(result.matchedId()).isNull();
        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternativeIds()).containsExactly("onyu");
    }

    @Test
    @DisplayName("이름이 일부만 겹치고 위치를 모르면 확인 필요")
    void partialName() {
        MatchResult result = match(candidate("온유", null, null), ONYU);

        assertThat(result.needsReview()).isTrue();
        assertThat(result.alternativeIds()).containsExactly("onyu");
    }

    @Test
    @DisplayName("비슷한 장소가 없으면 확인 필요, 비슷한 장소도 없음")
    void noMatch() {
        MatchResult result = match(candidate("노을 전망대", null, null), ONYU);

        assertThat(result.matchedId()).isNull();
        assertThat(result.alternativeIds()).isEmpty();
        assertThat(result.confidence()).isZero();
        assertThat(CandidateMatchPolicy.match(candidate("노을 전망대", null, null), List.of(), List.of()).needsReview()).isTrue();
    }

    @Test
    @DisplayName("이름 점수: 같으면 1, 포함이면 길이가 비슷할수록 높음, 아니면 두 글자 묶음 유사도")
    void nameScore() {
        assertThat(CandidateMatchPolicy.nameScore("Cafe Onyu", "cafe-onyu")).isEqualTo(1.0);
        assertThat(CandidateMatchPolicy.nameScore("스타벅스 성수점", "스타벅스"))
                .isGreaterThan(CandidateMatchPolicy.nameScore("스타벅스 성수역사거리점", "스타벅스"));
        assertThat(CandidateMatchPolicy.nameScore("노을전망대", "노을공원")).isBetween(0.0, 0.5);
    }

    private static MatchResult match(ExtractedCandidate candidate, PlaceOption... options) {
        // 실제 검색처럼 같은 건물의 장소와 이름이 비슷한 장소를 나눠 넘깁니다.
        List<PlaceOption> building = Stream.of(options)
                .filter(p -> CandidateMatchPolicy.sameBuilding(candidate, p)).toList();
        return CandidateMatchPolicy.match(candidate, building, List.of(options));
    }

    private static ExtractedCandidate candidate(String name, String address, String region) {
        return new ExtractedCandidate(name, address, region, null);
    }
}

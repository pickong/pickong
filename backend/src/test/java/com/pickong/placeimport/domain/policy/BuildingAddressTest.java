package com.pickong.placeimport.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class BuildingAddressTest {

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', value = {
            "서울 강남구 논현로 508                 | 서울특별시 강남구 논현로 508",
            "서울시 강남구 논현로 508 2층 201호      | 서울특별시 강남구 논현로 508",
            "서울 강남구 논현로 508, 1층 (역삼동)     | 서울특별시 강남구 논현로 508",
            "서울 강남구 논현로508                  | 서울특별시 강남구 논현로 508",
            "서울 강남구 테헤란로 4길 12             | 서울특별시 강남구 테헤란로4길 12",
            "대전 중구 중앙로 12번길 5               | 대전광역시 중구 중앙로12번길 5",
            "(06132) 서울 강남구 논현로 508-3       | 서울특별시 강남구 논현로 508-3",
            "강남구 논현로 508                      | 서울특별시 강남구 논현로 508",
            "서울 논현로 508                        | 서울특별시 강남구 논현로 508",
            "경기 분당구 판교역로 1                  | 경기도 성남시 분당구 판교역로 1",
            "세종시 한누리대로 1                     | 세종특별자치시 한누리대로 1",
            "서울 강남구 강남대로 지하 396            | 서울특별시 강남구 강남대로 지하 396",
    })
    @DisplayName("표기만 다르면 같은 건물")
    void same(String a, String b) {
        assertThat(sameBuilding(a, b)).isTrue();
        assertThat(sameBuilding(b, a)).isTrue();
    }

    @ParameterizedTest(name = "{0} ≠ {1}")
    @CsvSource(delimiter = '|', value = {
            "서울 강남구 논현로 508                 | 서울특별시 강남구 논현로 88",
            "서울 강남구 논현로 50                  | 서울특별시 강남구 논현로 508",
            "서울 강남구 논현로 508                 | 서울특별시 강남구 논현로 508-1",
            "서울 성동구 연무장길 12-3               | 서울특별시 성동구 연무장길 123",
            "서울 강남구 테헤란로 4                  | 서울특별시 강남구 테헤란로4길 12",
            "서울 강남구 테헤란로4길 12              | 서울특별시 강남구 테헤란로 12",
            "대전 중구 중앙로 12                    | 대전광역시 서구 둔산중앙로 12",
            "대전 동구 대학로 59                    | 대전광역시 유성구 대학로 59",
            "부산 중구 중앙대로 10                  | 대구광역시 중구 중앙대로 10",
            "서울 강남구 강남대로 396                | 서울특별시 강남구 강남대로 지하 396",
            "논현로 508                            | 서울특별시 강남구 논현로 508",
    })
    @DisplayName("도로명 · 번호 · 지역이 다르거나, 지역이 없어 비교할 수 없으면 같은 건물로 보지 않음")
    void notSame(String a, String b) {
        assertThat(sameBuilding(a, b)).isFalse();
        assertThat(sameBuilding(b, a)).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "서울 강남구", "서울 강남구 논현로", "서울 성동구 성수동2가 300-1", "성수역 3번 출구"})
    @DisplayName("도로명 · 건물번호가 없으면 건물을 알 수 없음")
    void unknown(String address) {
        assertThat(BuildingAddress.parse(address)).isEmpty();
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(delimiter = '|', nullValues = "없음", value = {
            "서울 성동구 연무장길12 2층          | 서울특별시 성동구 연무장길 12",
            "대전시 중구 중앙로 12번길 5-1       | 대전광역시 중구 중앙로12번길 5-1",
            "경기 성남시 분당구 판교역로 1       | 경기도 성남시 분당구 판교역로 1",
            "서울 강남구 강남대로 지하 396       | 서울특별시 강남구 강남대로 지하 396",
            "세종 한누리대로 1                   | 세종특별자치시 한누리대로 1",
            "강남구 논현로 508                   | 없음",
            "서울 논현로 508                     | 없음",
    })
    @DisplayName("상가 정보와 같은 형식의 주소. 시도나 시군구가 없으면 빈 값")
    void fullText(String address, String expected) {
        assertThat(BuildingAddress.parse(address).orElseThrow().fullText().orElse(null)).isEqualTo(expected);
    }

    private static boolean sameBuilding(String a, String b) {
        return BuildingAddress.parse(a).orElseThrow().isSameBuilding(BuildingAddress.parse(b).orElseThrow());
    }
}

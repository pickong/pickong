package com.pickong.placeimport.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.placeimport.domain.policy.AddressNormalizer.RoadAddress;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AddressNormalizerTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "서울특별시 강남구 테헤란로1길 42 B1층 1호 | 서울특별시 강남구 테헤란로1길 42",
            "서울 성동구 연무장17길 5 3.5층 (와니타 음악감상실) | 서울 성동구 연무장17길 5",
            "서울특별시 서초구 서초대로 411 지티타워 지하1층 | 서울특별시 서초구 서초대로 411",
            "서울 성동구 연무장5길 9-13, 1층 | 서울 성동구 연무장5길 9-13",
            "서울 강남구 테헤란로 지하 123 | 서울 강남구 테헤란로 지하 123",
            "서울 성동구 성수동2가 300-1 2층 | 서울 성동구 성수동2가 300-1",
            "강원 평창군 대관령면 횡계리 산12-3 | 강원 평창군 대관령면 횡계리 산12-3",
            "부산 해운대구 해운대해변로 264 (우동) | 부산 해운대구 해운대해변로 264",
    })
    @DisplayName("층 · 호수 · 건물명 · 괄호를 빼고 도로명 + 건물번호(또는 지번)까지만")
    void keyword(String address, String expected) {
        assertThat(AddressNormalizer.searchKeyword(address)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"성수동", "서울 강남구 테헤란로", "강남역 근처", "  "})
    @DisplayName("번호가 없으면 검색하지 않음 (여러 곳에 걸리므로)")
    void noKeyword(String address) {
        assertThat(AddressNormalizer.searchKeyword(address)).isEmpty();
        assertThat(AddressNormalizer.searchKeyword(null)).isEmpty();
    }

    @Test
    @DisplayName("도로명 주소면 시군구 · 도로명 · 지하 여부 · 본번 · 부번")
    void roadAddress() {
        assertThat(AddressNormalizer.roadAddress("서울특별시 강남구 테헤란로1길 42 B1층 1호"))
                .contains(new RoadAddress("강남구", "테헤란로1길", false, 42, 0));
        assertThat(AddressNormalizer.roadAddress("서울 성동구 연무장5길 9-13"))
                .contains(new RoadAddress("성동구", "연무장5길", false, 9, 13));
        assertThat(AddressNormalizer.roadAddress("세종특별자치시 한누리대로 2130"))
                .contains(new RoadAddress(null, "한누리대로", false, 2130, 0));
        assertThat(AddressNormalizer.roadAddress("서울 강남구 테헤란로 지하 123"))
                .contains(new RoadAddress("강남구", "테헤란로", true, 123, 0));
        assertThat(AddressNormalizer.roadAddress("서울 성동구 성수동2가 300-1")).isEmpty();
    }

    @Test
    @DisplayName("같은 지번: 동 · 번지가 같고 적힌 지역이 결과에도 있을 때만")
    void sameLot() {
        String result = "서울특별시 성동구 성수동2가 300-1 온유빌딩";
        assertThat(AddressNormalizer.isSameLot("서울 성동구 성수동2가 300-1", result)).isTrue();
        assertThat(AddressNormalizer.isSameLot("성수동2가 300-1번지 2층", result)).isTrue();
        assertThat(AddressNormalizer.isSameLot("서울 성동구 성수동2가 300", result)).isFalse();
        assertThat(AddressNormalizer.isSameLot("서울 성동구 성수동1가 300-1", result)).isFalse();
        assertThat(AddressNormalizer.isSameLot("부산 성동구 성수동2가 300-1", result)).isFalse();
        assertThat(AddressNormalizer.isSameLot("서울 성동구 연무장길 12", result)).isFalse();
        assertThat(AddressNormalizer.isSameLot("서울 성동구 성수동2가 300-1", "")).isFalse();
    }
}

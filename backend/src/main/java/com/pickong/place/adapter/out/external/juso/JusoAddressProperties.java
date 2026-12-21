package com.pickong.place.adapter.out.external.juso;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 주소 검색에 쓰는 행정안전부 도로명주소 API 설정 (pickong.place.address-search.juso.*, #629).
 * 승인키는 링크 가져오기와 같은 환경변수(JUSO_SEARCH_API_KEY · JUSO_COORD_API_KEY)로만 넣습니다.
 * 키가 없으면 주소 검색만 503이고, 지도를 움직여 위치를 지정하는 방법은 그대로입니다.
 *
 * @param searchKey     도로명주소 검색 API 승인키
 * @param coordKey      좌표제공 검색 API 승인키
 * @param baseUrl       API 주소 (기본 https://business.juso.go.kr)
 * @param timeout       호출마다 응답 시간 제한 (기본 5초)
 * @param coordInterval 좌표제공 API 호출 사이 최소 간격. 5초에 10번 넘게 부르지 않게 (기본 500ms)
 */
@ConfigurationProperties("pickong.place.address-search.juso")
public record JusoAddressProperties(String searchKey, String coordKey, String baseUrl, Duration timeout,
                                    Duration coordInterval) {

    public JusoAddressProperties {
        searchKey = searchKey == null ? "" : searchKey.strip();
        coordKey = coordKey == null ? "" : coordKey.strip();
        baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://business.juso.go.kr" : baseUrl.strip();
        timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
        coordInterval = coordInterval == null ? Duration.ofMillis(500) : coordInterval;
    }
}

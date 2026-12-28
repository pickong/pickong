package com.pickong.place.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.pickong.place.application.port.out.PlaceSearchQueryPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 링크 가져오기의 장소 매칭에 쓰는 이름 검색 (#333). 이름 키 규칙은 SQL(PlaceSearchQueryAdapter)과 같아야 합니다. */
class PlaceSearchServiceTest {

    @Test
    @DisplayName("이름 키: 공백(일반 · 탭 · 줄바꿈 · 전각 · 줄바꿈 없는 공백)을 모두 빼고 소문자로")
    void nameKey() {
        assertThat(PlaceSearchService.nameKey("카페 온유")).isEqualTo("카페온유");
        assertThat(PlaceSearchService.nameKey(" Cafe\tONYU\n")).isEqualTo("cafeonyu");
        assertThat(PlaceSearchService.nameKey("성수　카페")).isEqualTo("성수카페");
        assertThat(PlaceSearchService.nameKey("Blue Bottle")).isEqualTo("bluebottle");
        assertThat(PlaceSearchService.nameKey(null)).isEmpty();
    }

    @Test
    @DisplayName("공백을 뺀 이름이 2자보다 짧거나 limit이 1보다 작으면 조회하지 않음, limit은 최대값으로 줄임")
    void shortNamesAndLimit() {
        PlaceSearchQueryPort port = mock(PlaceSearchQueryPort.class);
        PlaceSearchService service = new PlaceSearchService(port);

        assertThat(service.searchByName(" 카 ", 5)).isEmpty();
        assertThat(service.searchByName("카페 온유", 0)).isEmpty();
        verify(port, never()).findByNameKey(anyString(), anyInt());

        service.searchByName("카 페", 1_000);
        verify(port).findByNameKey("카페", PlaceSearchService.MAX_LIMIT);
    }

    @Test
    @DisplayName("주소가 비었거나 limit이 1보다 작으면 조회하지 않음, limit은 최대값으로 줄임")
    void byRoadAddress() {
        PlaceSearchQueryPort port = mock(PlaceSearchQueryPort.class);
        PlaceSearchService service = new PlaceSearchService(port);

        assertThat(service.searchByRoadAddress(" ", 5)).isEmpty();
        assertThat(service.searchByRoadAddress(null, 5)).isEmpty();
        assertThat(service.searchByRoadAddress("서울특별시 성동구 연무장길 12", 0)).isEmpty();
        verify(port, never()).findByAddress(anyString(), anyInt());

        service.searchByRoadAddress(" 서울특별시 성동구 연무장길 12", 1_000);
        verify(port).findByAddress("서울특별시 성동구 연무장길 12", PlaceSearchService.MAX_BUILDING_LIMIT);
    }
}

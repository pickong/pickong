package com.pickong.place.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.pickong.common.error.BusinessException;
import com.pickong.common.error.CommonErrorCode;
import com.pickong.common.error.ErrorCode;
import com.pickong.place.application.dto.PlaceCluster;
import com.pickong.place.application.dto.PlaceMapGroup;
import com.pickong.place.application.dto.PlaceMapItem;
import com.pickong.place.application.dto.PlaceMapQuery;
import com.pickong.place.application.port.out.PlaceMapQueryPort;
import com.pickong.place.application.port.out.PlacePersistencePort;
import com.pickong.place.domain.PlaceErrorCode;
import com.pickong.place.domain.policy.MapCells;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PlaceQueryServiceTest {

    private static final PlaceMapQuery QUERY = new PlaceMapQuery(127.0, 37.4, 127.1, 37.5, null);

    @Mock
    PlacePersistencePort places;

    @Mock
    PlaceMapQueryPort placeMap;

    PlaceQueryService service;

    @BeforeEach
    void setUp() {
        service = new PlaceQueryService(places, placeMap);
    }

    @Test
    @DisplayName("좌표가 기준 이하면 격자로 묶지 않고 혼자인 장소와 같은 좌표 묶음을 나눈다")
    void fewSpots() {
        given(placeMap.groupBySpot(QUERY, PlaceQueryService.MAX_SPOTS + 1)).willReturn(List.of(single(), cluster()));

        var result = service.findMap(QUERY);

        assertThat(result.places()).hasSize(1);
        assertThat(result.clusters()).extracting(PlaceCluster::count).containsExactly(3L);
        verify(placeMap, never()).groupByGrid(any(), anyDouble());
    }

    @Test
    @DisplayName("좌표가 기준과 같으면 격자로 묶지 않는다")
    void exactlyMaxSpots() {
        given(placeMap.groupBySpot(QUERY, PlaceQueryService.MAX_SPOTS + 1))
                .willReturn(Collections.nCopies(PlaceQueryService.MAX_SPOTS, single()));

        assertThat(service.findMap(QUERY).places()).hasSize(PlaceQueryService.MAX_SPOTS);
        verify(placeMap, never()).groupByGrid(any(), anyDouble());
    }

    @Test
    @DisplayName("좌표가 기준을 넘으면 격자로 묶은 결과를 돌려준다")
    void manySpots() {
        given(placeMap.groupBySpot(QUERY, PlaceQueryService.MAX_SPOTS + 1))
                .willReturn(Collections.nCopies(PlaceQueryService.MAX_SPOTS + 1, single()));
        given(placeMap.groupByGrid(eq(QUERY), anyDouble())).willReturn(List.of(cluster(), single()));

        var result = service.findMap(QUERY);

        assertThat(result.places()).hasSize(1);
        assertThat(result.clusters()).hasSize(1);
    }

    @Test
    @DisplayName("줌을 받으면 범위 크기가 달라도 줌에 맞는 같은 칸으로 묶는다")
    void gridByZoom() {
        // 줌 15 화면을 100m씩 다르게 넓힌 두 범위
        PlaceMapQuery narrow = new PlaceMapQuery(127.022, 37.492, 127.033, 37.504, null, true, null, 15);
        PlaceMapQuery wide = new PlaceMapQuery(127.022, 37.488, 127.034, 37.505, null, true, null, 15);
        given(placeMap.groupByCells(any(), any())).willReturn(List.of());

        service.findMap(narrow);
        service.findMap(wide);

        verify(placeMap).groupByCells(narrow, MapCells.covering(127.022, 37.492, 127.033, 37.504, 0x1p-9));
        verify(placeMap).groupByCells(wide, MapCells.covering(127.022, 37.488, 127.034, 37.505, 0x1p-9));
        verify(placeMap, never()).groupByGrid(any(), anyDouble());
    }

    @Test
    @DisplayName("출처를 거르지 않는 묶음(장소 직접 추가 지도)도 좌표가 많으면 줌에 맞는 같은 칸으로 묶는다")
    void allSourcesGridByZoom() {
        PlaceMapQuery here = new PlaceMapQuery(127.022, 37.492, 127.033, 37.504, null, null, null, 15);
        PlaceMapQuery moved = new PlaceMapQuery(127.024, 37.488, 127.036, 37.505, null, null, null, 15);
        given(placeMap.groupBySpot(any(), eq(PlaceQueryService.MAX_SPOTS + 1)))
                .willReturn(Collections.nCopies(PlaceQueryService.MAX_SPOTS + 1, single()));
        given(placeMap.groupByCells(any(), any())).willReturn(List.of(cluster()));

        assertThat(service.findMap(here).clusters()).hasSize(1);
        service.findMap(moved);

        verify(placeMap).groupByCells(here, MapCells.covering(127.022, 37.492, 127.033, 37.504, 0x1p-9));
        verify(placeMap).groupByCells(moved, MapCells.covering(127.024, 37.488, 127.036, 37.505, 0x1p-9));
        verify(placeMap, never()).groupByGrid(any(), anyDouble());
    }

    @Test
    @DisplayName("줌에 비해 범위가 너무 넓으면 칸이 수만 개가 되지 않도록 범위로 칸 크기를 정한다")
    void gridByZoomTooManyCells() {
        PlaceMapQuery query = new PlaceMapQuery(127.0, 37.4, 127.1, 37.5, null, true, null, 21);
        given(placeMap.groupByGrid(any(), anyDouble())).willReturn(List.of());

        service.findMap(query);

        verify(placeMap).groupByGrid(query, 0x1p-6);
    }

    @Test
    @DisplayName("받는 범위를 벗어난 줌은 조회하지 않고 거절한다")
    void invalidZoom() {
        assertRejected(new PlaceMapQuery(127.0, 37.4, 127.01, 37.41, null, true, null, 10), CommonErrorCode.INVALID_INPUT);
        assertRejected(new PlaceMapQuery(127.0, 37.4, 127.01, 37.41, null, true, null, 22), CommonErrorCode.INVALID_INPUT);
        verifyNoInteractions(placeMap);
    }

    @Test
    @DisplayName("목록은 최대 개수를 전달한다")
    void list() {
        given(placeMap.list(QUERY, PlaceQueryService.MAX_LIST)).willReturn(List.of());

        assertThat(service.findInBounds(QUERY)).isEmpty();
        verify(placeMap).list(QUERY, PlaceQueryService.MAX_LIST);
    }

    @Test
    @DisplayName("잘못된 범위는 조회하지 않고 거절한다")
    void invalidBounds() {
        assertRejected(new PlaceMapQuery(127.0, 37.0, 127.1, 91.0, null), PlaceErrorCode.INVALID_COORDINATES);
        assertRejected(new PlaceMapQuery(-181.0, 37.0, 127.1, 38.0, null), PlaceErrorCode.INVALID_COORDINATES);
        assertRejected(new PlaceMapQuery(127.1, 37.0, 127.0, 38.0, null), CommonErrorCode.INVALID_INPUT);
        assertRejected(new PlaceMapQuery(127.0, 38.0, 127.1, 37.0, null), CommonErrorCode.INVALID_INPUT);
        verifyNoInteractions(placeMap);
    }

    @Test
    @DisplayName("한 변이 너무 긴 범위는 묶음 · 목록 모두 조회하지 않고 거절한다")
    void tooLargeBounds() {
        // 서울 전체 정도의 범위
        assertRejected(new PlaceMapQuery(126.76, 37.41, 127.18, 37.70, null), PlaceErrorCode.BOUNDS_TOO_LARGE);
        verifyNoInteractions(placeMap);
    }

    @Test
    @DisplayName("빈 카테고리는 전체로 본다")
    void blankCategory() {
        assertThat(new PlaceMapQuery(127, 37, 128, 38, " ").category()).isNull();
        assertThat(new PlaceMapQuery(127, 37, 128, 38, " CAFE ").category()).isEqualTo("CAFE");
    }

    private void assertRejected(PlaceMapQuery query, ErrorCode code) {
        assertThatThrownBy(() -> service.findMap(query))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
        assertThatThrownBy(() -> service.findInBounds(query))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private static PlaceMapGroup single() {
        return new PlaceMapGroup(
                new PlaceCluster(37.45, 127.05, 1, 127.05, 37.45, 127.05, 37.45),
                new PlaceMapItem(UUID.randomUUID(), "책방", "서울", 37.45, 127.05, "SHOP", "SYSTEM"));
    }

    private static PlaceMapGroup cluster() {
        return new PlaceMapGroup(new PlaceCluster(37.45, 127.05, 3, 127.04, 37.44, 127.06, 37.46), null);
    }
}

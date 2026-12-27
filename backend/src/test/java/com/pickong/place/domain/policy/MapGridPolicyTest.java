package com.pickong.place.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MapGridPolicyTest {

    @Test
    @DisplayName("긴 변은 최대 칸 수의 절반에서 최대 칸 수 사이로 나뉜다")
    void cellCount() {
        for (double width : new double[] {0.002, 0.01, 0.0375, 0.1, 1, 30}) {
            double cells = width / MapGridPolicy.cellSize(127, 37.5, 127 + width, 37.5 + width / 100);
            assertThat(cells).isBetween(MapGridPolicy.MAX_CELLS_PER_SIDE / 2.0 - 1e-6, MapGridPolicy.MAX_CELLS_PER_SIDE + 1e-6);
        }
    }

    @Test
    @DisplayName("크기가 같은 범위는 지도를 옮겨도 칸 크기가 같다")
    void stableWhenPanning() {
        double before = MapGridPolicy.cellSize(127.00, 37.49, 127.03, 37.50);
        double after = MapGridPolicy.cellSize(127.01, 37.50, 127.04, 37.51);
        assertThat(after).isEqualTo(before);
    }

    @Test
    @DisplayName("넓을수록 칸이 크다")
    void growsWithBounds() {
        assertThat(MapGridPolicy.cellSize(126, 37, 128, 38)).isGreaterThan(MapGridPolicy.cellSize(127, 37.5, 127.01, 37.51));
    }

    @Test
    @DisplayName("점이나 전 세계 범위에도 0보다 큰 유한한 값을 돌려준다")
    void extremes() {
        assertThat(MapGridPolicy.cellSize(127, 37, 127, 37)).isPositive().isFinite();
        assertThat(MapGridPolicy.cellSize(-180, -90, 180, 90)).isPositive().isFinite();
    }

    @Test
    @DisplayName("줌으로 정한 칸은 한 단계 확대하면 정확히 절반이라, 확대해도 칸 경계가 어긋나지 않는다")
    void cellSizeAtZoom() {
        assertThat(MapGridPolicy.cellSizeAtZoom(12)).isEqualTo(0x1p-6);
        for (int zoom = MapGridPolicy.MIN_ZOOM; zoom < MapGridPolicy.MAX_ZOOM; zoom++) {
            assertThat(MapGridPolicy.cellSizeAtZoom(zoom + 1)).isEqualTo(MapGridPolicy.cellSizeAtZoom(zoom) / 2);
        }
    }

    @Test
    @DisplayName("줌에 비해 범위가 너무 넓으면 줌 기준 격자를 쓰지 않는다")
    void fitsZoom() {
        assertThat(MapGridPolicy.fitsZoom(127.022, 37.492, 127.033, 37.504, 15)).isTrue();
        assertThat(MapGridPolicy.fitsZoom(127.0, 37.4, 127.1, 37.5, 21)).isFalse();
    }
}

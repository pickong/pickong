package com.pickong.place.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MapCellsTest {

    @Test
    @DisplayName("요청한 범위를 모두 덮고, 한 변이 두 칸 넘게 넓어지지 않는다")
    void coversBounds() {
        for (int zoom = MapGridPolicy.MIN_ZOOM; zoom <= 17; zoom++) {
            double cell = MapGridPolicy.cellSizeAtZoom(zoom);
            MapCells cells = MapCells.covering(127.022, 37.492, 127.033, 37.504, cell);

            assertThat(cells.west()).isLessThanOrEqualTo(127.022);
            assertThat(cells.east()).isGreaterThanOrEqualTo(127.033);
            assertThat(cells.south()).isLessThanOrEqualTo(37.492);
            assertThat(cells.north()).isGreaterThanOrEqualTo(37.504);
            assertThat(cells.east() - cells.west()).isLessThan(0.011 + 2 * cell + 1e-6);
            // 위도 1도는 메르카토르에서 1도보다 길어, 위도로 되돌리면 한 칸이 cell보다 짧습니다.
            assertThat(cells.north() - cells.south()).isLessThan(0.012 + 2 * cell + 1e-6);
        }
    }

    @Test
    @DisplayName("같은 칸 안에서 범위가 조금 움직여도 덮는 칸이 같다")
    void stable() {
        assertThat(MapCells.covering(127.0230, 37.4930, 127.0330, 37.5040, 0x1p-9))
                .isEqualTo(MapCells.covering(127.0231, 37.4932, 127.0331, 37.5042, 0x1p-9));
    }

    @Test
    @DisplayName("세로 칸 경계 위도로 구한 칸 번호가 투영으로 구한 번호와 같다")
    void rowEdges() {
        MapCells cells = MapCells.covering(127.022, 37.492, 127.033, 37.504, 0x1p-9);
        double[] edges = cells.rowEdgeLatitudes();

        assertThat(edges).hasSize((int) (cells.maxY() - cells.minY() + 2)).isSorted();
        for (int row = 0; row < edges.length - 1; row++) {
            double middle = (edges[row] + edges[row + 1]) / 2;
            assertThat((long) Math.floor(MapGridPolicy.mercatorLatitude(middle) / 0x1p-9)).isEqualTo(cells.minY() + row);
        }
    }
}

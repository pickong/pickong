package com.pickong.place.adapter.out.persistence.query;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.TestcontainersConfiguration;
import com.pickong.place.application.dto.PlaceCluster;
import com.pickong.place.application.dto.PlaceMapGroup;
import com.pickong.place.application.dto.PlaceMapItem;
import com.pickong.place.application.dto.PlaceMapQuery;
import com.pickong.place.application.port.out.PlaceMapQueryPort;
import com.pickong.place.domain.policy.MapCells;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 지도 묶음 SQL. PostGIS 컨테이너에서 실행합니다. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class PlaceMapQueryAdapterTest {

    /** 다른 테스트 데이터와 겹치지 않는 바다 위 범위 */
    private static final PlaceMapQuery AREA = new PlaceMapQuery(130.0, 35.0, 130.1, 35.1, null);

    @Autowired
    PlaceMapQueryPort port;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    @DisplayName("같은 좌표는 묶고 혼자인 장소는 장소 값을 돌려준다")
    void groupBySpot() {
        insert("가", 130.05, 35.05, "CAFE");
        insert("나", 130.05, 35.05, "SHOP");
        insert("다", 130.06, 35.05, "CAFE");

        List<PlaceMapGroup> groups = port.groupBySpot(AREA, 10);

        assertThat(groups).hasSize(2);
        assertThat(groups).filteredOn(g -> g.single() != null).singleElement()
                .satisfies(g -> assertThat(g.single().name()).isEqualTo("다"));
        assertThat(groups).filteredOn(g -> g.single() == null).singleElement().satisfies(g -> {
            PlaceCluster cluster = g.cluster();
            assertThat(cluster.count()).isEqualTo(2);
            assertThat(cluster.west()).isEqualTo(cluster.east()).isEqualTo(130.05);
            assertThat(cluster.south()).isEqualTo(cluster.north()).isEqualTo(35.05);
        });
        assertThat(port.groupBySpot(AREA, 1)).hasSize(1);
    }

    @Test
    @DisplayName("격자로 묶으면 장소 수가 보존되고 범위가 묶인 장소를 모두 포함한다")
    void groupByGrid() {
        insert("가", 130.011, 35.011, "CAFE");
        insert("나", 130.012, 35.012, "CAFE");
        insert("다", 130.013, 35.011, "CAFE");
        insert("라", 130.09, 35.09, "CAFE");

        List<PlaceMapGroup> groups = port.groupByGrid(AREA, 0.0625);

        assertThat(groups.stream().mapToLong(g -> g.cluster().count()).sum()).isEqualTo(4);
        assertThat(groups).filteredOn(g -> g.single() == null).singleElement().satisfies(g -> {
            assertThat(g.cluster().count()).isEqualTo(3);
            assertThat(g.cluster().west()).isEqualTo(130.011);
            assertThat(g.cluster().east()).isEqualTo(130.013);
            assertThat(g.cluster().south()).isEqualTo(35.011);
            assertThat(g.cluster().north()).isEqualTo(35.012);
        });
        assertThat(groups).filteredOn(g -> g.single() != null).singleElement()
                .satisfies(g -> assertThat(g.single().name()).isEqualTo("라"));
    }

    @Test
    @DisplayName("묶음의 한 점 범위로 그 좌표의 장소만 이름순으로 읽는다")
    void listAtSpot() {
        insert("나", 130.0512345678901, 35.0512345678901, "CAFE");
        insert("가", 130.0512345678901, 35.0512345678901, "SHOP");
        insert("옆집", 130.0512355, 35.0512345678901, "SHOP");
        PlaceCluster spot = port.groupBySpot(AREA, 10).stream()
                .filter(g -> g.single() == null).findFirst().orElseThrow().cluster();

        PlaceMapQuery query = new PlaceMapQuery(spot.west(), spot.south(), spot.east(), spot.north(), null);

        assertThat(port.list(query, 10)).extracting(PlaceMapItem::name).containsExactly("가", "나");
        assertThat(port.list(query, 1)).hasSize(1);
    }

    @Test
    @DisplayName("카테고리로 거른다")
    void category() {
        insert("가", 130.05, 35.05, "CAFE");
        insert("나", 130.06, 35.05, "SHOP");
        PlaceMapQuery cafes = new PlaceMapQuery(AREA.west(), AREA.south(), AREA.east(), AREA.north(), "CAFE");

        assertThat(port.list(cafes, 10)).extracting(PlaceMapItem::name).containsExactly("가");
        assertThat(port.groupBySpot(cafes, 10)).hasSize(1);
        assertThat(port.groupByGrid(cafes, 0.0625)).hasSize(1);
    }

    @Test
    @DisplayName("출처가 SYSTEM인 장소만 · SYSTEM이 아닌 장소만 거른다")
    void system() {
        insert("시스템", 130.05, 35.05, "CAFE");
        insert("직접", 130.06, 35.05, "CAFE");
        jdbc.update("UPDATE places SET source_type = 'CUSTOM' WHERE name = '직접'");
        PlaceMapQuery systemOnly = new PlaceMapQuery(AREA.west(), AREA.south(), AREA.east(), AREA.north(), null, true);
        PlaceMapQuery withoutSystem = new PlaceMapQuery(AREA.west(), AREA.south(), AREA.east(), AREA.north(), null, false);

        assertThat(port.list(systemOnly, 10)).extracting(PlaceMapItem::name).containsExactly("시스템");
        assertThat(port.list(withoutSystem, 10)).extracting(PlaceMapItem::name).containsExactly("직접");
        assertThat(port.list(AREA, 10)).hasSize(2);
        assertThat(port.groupBySpot(withoutSystem, 10)).singleElement()
                .satisfies(g -> assertThat(g.single().name()).isEqualTo("직접"));
        assertThat(port.groupByGrid(withoutSystem, 0.0625)).singleElement()
                .satisfies(g -> assertThat(g.single().name()).isEqualTo("직접"));
    }

    @Test
    @DisplayName("회원이 저장한 장소를 빼면 묶음 개수와 목록에서 모두 빠지고, 다른 회원의 저장은 상관없다")
    void notSavedBy() {
        insert("내 저장", 130.011, 35.011, "CAFE");
        insert("남의 저장", 130.012, 35.011, "CAFE");
        insert("아무도", 130.013, 35.011, "CAFE");
        long me = user("map_me");
        save(me, "내 저장");
        save(user("map_other"), "남의 저장");
        PlaceMapQuery query = new PlaceMapQuery(AREA.west(), AREA.south(), AREA.east(), AREA.north(), null, true, me, null);

        assertThat(port.groupByGrid(AREA, 0.0625)).singleElement()
                .satisfies(g -> assertThat(g.cluster().count()).isEqualTo(3));
        assertThat(port.groupByGrid(query, 0.0625)).singleElement()
                .satisfies(g -> assertThat(g.cluster().count()).isEqualTo(2));
        assertThat(port.groupBySpot(query, 10)).hasSize(2);
        assertThat(port.list(query, 10)).extracting(PlaceMapItem::name).containsExactlyInAnyOrder("남의 저장", "아무도");
    }

    @Test
    @DisplayName("칸으로 묶으면 범위에 걸친 칸은 범위 밖 장소까지 세고, 걸치지 않은 칸은 세지 않는다")
    void groupByCells() {
        double cell = 0x1p-6; // 0.015625도. 경도 130은 칸 경계입니다
        insert("범위 안", 130.010, 35.011, "CAFE");
        insert("같은 칸, 범위 밖", 130.014, 35.011, "CAFE");
        insert("옆 칸", 130.016, 35.011, "CAFE");
        PlaceMapQuery query = new PlaceMapQuery(130.005, 35.0105, 130.012, 35.0115, null, true, null, 12);

        assertThat(port.groupByGrid(query, cell)).singleElement()
                .satisfies(g -> assertThat(g.single().name()).isEqualTo("범위 안"));
        assertThat(port.groupByCells(query, covering(query, cell))).singleElement().satisfies(g -> {
            assertThat(g.cluster().count()).isEqualTo(2);
            assertThat(g.cluster().east()).isEqualTo(130.014);
        });
    }

    @Test
    @DisplayName("칸으로 묶으면 지도를 조금 옮겨도 같은 칸의 묶음은 개수와 위치가 같다")
    void groupByCellsIsStable() {
        for (int i = 0; i < 40; i++) {
            insert("장소" + i, 130.001 + i * 0.0011, 35.001 + (i * 7 % 40) * 0.0011, "CAFE");
        }
        PlaceMapQuery here = new PlaceMapQuery(130.005, 35.005, 130.030, 35.030, null, true, null, 12);
        PlaceMapQuery moved = new PlaceMapQuery(130.009, 35.008, 130.030, 35.030, null, true, null, 12);

        assertThat(port.groupByCells(moved, covering(moved, 0x1p-6)))
                .isEqualTo(port.groupByCells(here, covering(here, 0x1p-6)));
        assertThat(port.groupByGrid(moved, 0x1p-6)).isNotEqualTo(port.groupByGrid(here, 0x1p-6));
    }

    @Test
    @DisplayName("칸으로 묶은 위치는 소수 일곱째 자리로 맞추고, 혼자 있는 장소의 좌표는 그대로 둔다")
    void groupByCellsRoundsClusterPosition() {
        insert("가", 130.0101, 35.0111, "CAFE");
        insert("나", 130.0102, 35.0111, "CAFE");
        insert("다", 130.0102, 35.0112, "CAFE");
        insert("혼자", 130.0201234567891, 35.0111234567891, "CAFE");
        PlaceMapQuery query = new PlaceMapQuery(130.005, 35.005, 130.025, 35.012, null, true, null, 12);

        List<PlaceMapGroup> groups = port.groupByCells(query, covering(query, 0x1p-6));

        assertThat(groups).filteredOn(g -> g.single() == null).singleElement().satisfies(g -> {
            assertThat(g.cluster().longitude()).isEqualTo(130.0101667);
            assertThat(g.cluster().latitude()).isEqualTo(35.0111333);
        });
        assertThat(groups).filteredOn(g -> g.single() != null).singleElement().satisfies(g -> {
            assertThat(g.single().longitude()).isEqualTo(130.0201234567891);
            assertThat(g.single().latitude()).isEqualTo(35.0111234567891);
        });
    }

    @Test
    @DisplayName("칸으로 묶어도 비공개 · 삭제된 장소, 다른 카테고리 · 출처, 회원이 저장한 장소는 세지 않는다")
    void groupByCellsFilters() {
        insert("보임", 130.010, 35.011, "CAFE");
        insert("비공개", 130.010, 35.011, "CAFE");
        insert("삭제", 130.010, 35.011, "CAFE");
        insert("다른 카테고리", 130.010, 35.011, "SHOP");
        insert("직접", 130.010, 35.011, "CAFE");
        insert("저장", 130.010, 35.011, "CAFE");
        jdbc.update("UPDATE places SET visibility = 'PRIVATE' WHERE name = '비공개'");
        jdbc.update("UPDATE places SET deleted_at = now() WHERE name = '삭제'");
        jdbc.update("UPDATE places SET source_type = 'CUSTOM' WHERE name = '직접'");
        long me = user("map_me");
        save(me, "저장");
        PlaceMapQuery query = new PlaceMapQuery(130.005, 35.005, 130.012, 35.012, "CAFE", true, me, 12);

        assertThat(port.groupByCells(query, covering(query, 0x1p-6))).singleElement()
                .satisfies(g -> assertThat(g.single().name()).isEqualTo("보임"));
    }

    @Test
    @DisplayName("범위 밖 · 비공개 · 삭제된 장소는 읽지 않는다")
    void hidden() {
        insert("밖", 130.2, 35.05, "CAFE");
        insert("비공개", 130.05, 35.05, "CAFE");
        insert("삭제", 130.06, 35.05, "CAFE");
        jdbc.update("UPDATE places SET visibility = 'PRIVATE' WHERE name = '비공개'");
        jdbc.update("UPDATE places SET deleted_at = now() WHERE name = '삭제'");

        assertThat(port.list(AREA, 10)).isEmpty();
        assertThat(port.groupBySpot(AREA, 10)).isEmpty();
        assertThat(port.groupByGrid(AREA, 0.0625)).isEmpty();
    }

    private static MapCells covering(PlaceMapQuery query, double cellSize) {
        return MapCells.covering(query.west(), query.south(), query.east(), query.north(), cellSize);
    }

    private long user(String username) {
        return jdbc.queryForObject("INSERT INTO users (username) VALUES (?) RETURNING id", Long.class, username);
    }

    private void save(long userId, String placeName) {
        jdbc.update("""
                INSERT INTO saved_places (user_id, place_id, source_type)
                SELECT ?, id, 'SEARCH' FROM places WHERE name = ?
                """, userId, placeName);
    }

    private void insert(String name, double lng, double lat, String category) {
        jdbc.update("""
                INSERT INTO places (source_type, name, location, category)
                VALUES ('SYSTEM', ?, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography, ?)
                """, name, lng, lat, category);
    }
}

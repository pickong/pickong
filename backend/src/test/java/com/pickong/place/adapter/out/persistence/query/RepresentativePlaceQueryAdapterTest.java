package com.pickong.place.adapter.out.persistence.query;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.TestcontainersConfiguration;
import com.pickong.place.application.dto.RepresentativeCell;
import com.pickong.place.application.port.out.RepresentativePlaceQueryPort;
import com.pickong.place.domain.policy.MapCells;
import com.pickong.place.domain.policy.MapGridPolicy;
import com.pickong.place.domain.policy.RepresentativeRanking;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 격자 대표 장소 SQL. PostGIS 컨테이너에서 실행합니다. 장소는 다른 테스트와 겹치지 않는 바다 위에 둡니다. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class RepresentativePlaceQueryAdapterTest {

    /** 줌 12의 칸(0.015625도). 경도 130은 칸 경계입니다 */
    private static final double CELL = MapGridPolicy.cellSizeAtZoom(12);
    private static final MapCells ONE_CELL = MapCells.covering(130.001, 35.011, 130.002, 35.012, CELL);

    @Autowired
    RepresentativePlaceQueryPort port;

    @Autowired
    JdbcTemplate jdbc;

    long me;

    @BeforeEach
    void setUp() {
        me = user("rep_me");
    }

    @Test
    @DisplayName("칸마다 공개 id 순서로 정한 수만큼 고르고, 넣은 순서와 관계없이 같은 결과다")
    void topPerCell() {
        for (int i = 7; i >= 1; i--) {
            insert(i, "장소" + i, 130.001, 35.011, "CAFE");
        }
        insert(9, "옆 칸", 130.020, 35.011, "CAFE");

        List<RepresentativeCell> cells = find(MapCells.covering(130.001, 35.011, 130.020, 35.012, CELL), null);

        assertThat(cells).extracting(RepresentativePlaceQueryAdapterTest::names).containsExactly(
                List.of("장소1", "장소2", "장소3", "장소4", "장소5"), List.of("옆 칸"));
        assertThat(cells.getFirst().candidates().getFirst()).satisfies(first -> {
            assertThat(first.tier()).isEqualTo(RepresentativeRanking.DEFAULT_TIER);
            assertThat(first.place().longitude()).isEqualTo(130.001);
            assertThat(first.place().latitude()).isEqualTo(35.011);
            assertThat(first.place().category()).isEqualTo("CAFE");
        });
    }

    @Test
    @DisplayName("화면에 걸친 칸은 화면 밖 부분까지 보고 골라, 화면을 옮겨도 같은 칸의 후보가 같다")
    void wholeCell() {
        insert(1, "화면 밖", 130.014, 35.011, "CAFE");
        insert(2, "화면 안", 130.001, 35.011, "CAFE");
        insert(3, "걸치지 않은 칸", 130.0157, 35.011, "CAFE");

        assertThat(find(ONE_CELL, null)).extracting(RepresentativePlaceQueryAdapterTest::names)
                .containsExactly(List.of("화면 밖", "화면 안"));
        assertThat(find(MapCells.covering(130.012, 35.011, 130.015, 35.012, CELL), null)).isEqualTo(find(ONE_CELL, null));
    }

    @Test
    @DisplayName("확대해서 칸이 나뉘어도 1위였던 장소는 새 칸에서도 1위다")
    void keepsFirstWhenZoomingIn() {
        insert(1, "가", 130.012, 35.011, "CAFE");
        insert(2, "나", 130.011, 35.011, "CAFE");
        insert(3, "다", 130.001, 35.011, "CAFE");

        List<RepresentativeCell> deeper = find(MapCells.covering(130.001, 35.011, 130.015, 35.011, CELL / 2), null);

        assertThat(names(find(ONE_CELL, null).getFirst()).getFirst()).isEqualTo("가");
        assertThat(deeper).extracting(cell -> names(cell).getFirst()).containsExactlyInAnyOrder("가", "다");
    }

    @Test
    @DisplayName("비공개 · 삭제 · SYSTEM이 아닌 장소와 내가 저장한 장소는 빠지고, 남의 저장은 상관없다")
    void hidden() {
        insert(1, "비공개", 130.001, 35.011, "CAFE");
        insert(2, "삭제", 130.001, 35.011, "CAFE");
        insert(3, "직접", 130.001, 35.011, "CAFE");
        insert(4, "내 저장", 130.001, 35.011, "CAFE");
        insert(5, "남의 저장", 130.001, 35.011, "CAFE");
        jdbc.update("UPDATE places SET visibility = 'PRIVATE' WHERE name = '비공개'");
        jdbc.update("UPDATE places SET deleted_at = now() WHERE name = '삭제'");
        jdbc.update("UPDATE places SET source_type = 'CUSTOM' WHERE name = '직접'");
        save(me, "내 저장");
        save(user("rep_other"), "남의 저장");

        assertThat(find(ONE_CELL, null)).extracting(RepresentativePlaceQueryAdapterTest::names)
                .containsExactly(List.of("남의 저장"));
    }

    @Test
    @DisplayName("카테고리를 고르면 그 카테고리 안에서 고르고, 없으면 빈 목록이다")
    void category() {
        insert(1, "식당", 130.001, 35.011, "RESTAURANT");
        insert(2, "카페", 130.001, 35.011, "CAFE");

        assertThat(find(ONE_CELL, "CAFE")).extracting(RepresentativePlaceQueryAdapterTest::names)
                .containsExactly(List.of("카페"));
        assertThat(find(ONE_CELL, "SHOP")).isEmpty();
    }

    @Test
    @DisplayName("카테고리 등급을 정하면 등급이 먼저이고, 같은 등급 안에서만 공개 id 순이다")
    void tiers() {
        insert(1, "소매", 130.001, 35.011, "SHOP");
        insert(2, "정하지 않음", 130.001, 35.011, "ETC");
        insert(3, "카페", 130.001, 35.011, "CAFE");
        insert(4, "식당", 130.001, 35.011, "RESTAURANT");
        RepresentativeRanking ranking = new RepresentativeRanking(3, Map.of("CAFE", 0, "RESTAURANT", 0, "SHOP", 2));

        List<RepresentativeCell> cells = port.topPerCell(ONE_CELL, null, me, ranking);

        assertThat(cells).extracting(RepresentativePlaceQueryAdapterTest::names)
                .containsExactly(List.of("카페", "식당", "정하지 않음"));
        assertThat(cells.getFirst().candidates()).extracting(RepresentativeCell.Candidate::tier).containsExactly(0, 0, 1);
    }

    private List<RepresentativeCell> find(MapCells cells, String category) {
        return port.topPerCell(cells, category, me, RepresentativeRanking.CURRENT);
    }

    private static List<String> names(RepresentativeCell cell) {
        return cell.candidates().stream().map(candidate -> candidate.place().name()).toList();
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

    /** order가 공개 id의 순서입니다 */
    private void insert(int order, String name, double lng, double lat, String category) {
        jdbc.update("""
                INSERT INTO places (public_id, source_type, name, location, category)
                VALUES (CAST(? AS uuid), 'SYSTEM', ?, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography, ?)
                """, "%08d-0000-4000-8000-000000000000".formatted(order), name, lng, lat, category);
    }
}

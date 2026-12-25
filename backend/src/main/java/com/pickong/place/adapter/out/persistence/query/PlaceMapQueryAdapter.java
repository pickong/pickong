package com.pickong.place.adapter.out.persistence.query;

import com.pickong.place.application.dto.PlaceCluster;
import com.pickong.place.application.dto.PlaceMapGroup;
import com.pickong.place.application.dto.PlaceMapItem;
import com.pickong.place.application.dto.PlaceMapQuery;
import com.pickong.place.application.port.out.PlaceMapQueryPort;
import com.pickong.place.domain.policy.MapCells;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 지도 범위 안의 장소를 좌표 · 격자로 묶어 읽습니다. 값은 항상 바인딩합니다. */
@Component
public class PlaceMapQueryAdapter implements PlaceMapQueryPort {

    /**
     * 범위 조건. 출처 조건은 SYSTEM 장소를 묶음과 따로 그리기 위한 것입니다 (PlaceMapQuery.system).
     * &&는 float 정밀도의 사각형 비교라 경계 밖 장소가 섞일 수 있어 좌표를 한 번 더 비교합니다.
     * 마지막 조건은 회원이 저장한 장소를 뺍니다 (PlaceMapQuery.notSavedBy). 회원이 null이면 빈 목록이라 아무것도 빼지 않습니다.
     * saved_places는 savedplace 모듈 테이블이지만 query/ 아래 읽기 전용 SQL이라 허용합니다 (blueprint 6.1).
     */
    private static final String WHERE_IN_BOUNDS = """
             WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL
               AND p.location::geometry && ST_MakeEnvelope(?, ?, ?, ?, 4326)
               AND ST_X(p.location::geometry) BETWEEN ? AND ?
               AND ST_Y(p.location::geometry) BETWEEN ? AND ?
               AND (CAST(? AS varchar) IS NULL OR p.category = ?)
               AND (CAST(? AS boolean) IS NULL OR (p.source_type = 'SYSTEM') = CAST(? AS boolean))
               AND p.id NOT IN (SELECT sp.place_id FROM saved_places sp WHERE sp.user_id = CAST(? AS bigint))
            """;

    /** 묶는 동안에는 좌표만 다룹니다. 장소 값은 혼자 있는 장소만 나중에 읽습니다. */
    private static final String SPOTS = """
            SELECT p.id, ST_X(p.location::geometry) AS lng, ST_Y(p.location::geometry) AS lat
              FROM places p
            """ + WHERE_IN_BOUNDS;

    private static final String GROUP_COLUMNS = """
            SELECT count(*) AS cnt, avg(lng) AS lng, avg(lat) AS lat,
                   min(lng) AS west, min(lat) AS south, max(lng) AS east, max(lat) AS north, min(id) AS first_id
              FROM spots
            """;

    private static final String SELECT_GROUPS = """
            SELECT g.cnt, g.lng, g.lat, g.west, g.south, g.east, g.north,
                   p.public_id, p.name, p.address, p.category, p.source_type
              FROM groups g LEFT JOIN places p ON g.cnt = 1 AND p.id = g.first_id
             ORDER BY g.first_id
            """;

    private static final String BY_SPOT = "WITH spots AS (" + SPOTS + "), groups AS ("
            + GROUP_COLUMNS + " GROUP BY lng, lat LIMIT ?) " + SELECT_GROUPS;

    private static final String BY_GRID = "WITH spots AS (" + SPOTS + "), groups AS ("
            + GROUP_COLUMNS + " GROUP BY floor(lng / ?), floor(degrees(ln(tan(radians(45 + lat / 2)))) / ?)) "
            + SELECT_GROUPS;

    /**
     * 칸 번호로 한 번 더 걸러, 넉넉하게 읽은 옆 칸의 장소가 따로 묶이지 않게 합니다.
     * 평균은 더하는 순서(읽는 순서)에 따라 마지막 자리가 달라져, 같은 묶음도 화면이 위치가 바뀐 것으로 보고 다시 그립니다.
     * 그래서 묶음 위치는 소수 일곱째 자리(약 1cm)로 맞춥니다. 혼자 있는 장소는 원래 좌표 그대로입니다.
     */
    private static final String BY_CELLS = "WITH spots AS (" + SPOTS + """
            ), cells AS (
            SELECT *, floor(lng / ?) AS x, floor(degrees(ln(tan(radians(45 + lat / 2)))) / ?) AS y FROM spots
            ), groups AS (
            """ + GROUP_COLUMNS.replace("FROM spots", "FROM cells")
                    .replace("avg(lng)", "CASE count(*) WHEN 1 THEN min(lng) ELSE round(avg(lng)::numeric, 7) END")
                    .replace("avg(lat)", "CASE count(*) WHEN 1 THEN min(lat) ELSE round(avg(lat)::numeric, 7) END")
            + " WHERE x BETWEEN ? AND ? AND y BETWEEN ? AND ? GROUP BY x, y) " + SELECT_GROUPS;

    private static final String LIST = """
            SELECT p.public_id, p.name, p.address, p.category, p.source_type,
                   ST_X(p.location::geometry) AS lng, ST_Y(p.location::geometry) AS lat
              FROM places p
            """ + WHERE_IN_BOUNDS + " ORDER BY p.name, p.id LIMIT ?";

    private final JdbcTemplate jdbc;

    public PlaceMapQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PlaceMapGroup> groupBySpot(PlaceMapQuery query, int limit) {
        return jdbc.query(BY_SPOT, (rs, rowNum) -> toGroup(rs), arguments(query, limit));
    }

    @Override
    public List<PlaceMapGroup> groupByGrid(PlaceMapQuery query, double cellSize) {
        return jdbc.query(BY_GRID, (rs, rowNum) -> toGroup(rs), arguments(query, cellSize, cellSize));
    }

    @Override
    public List<PlaceMapGroup> groupByCells(PlaceMapQuery query, MapCells cells) {
        PlaceMapQuery area = new PlaceMapQuery(cells.west(), cells.south(), cells.east(), cells.north(),
                query.category(), query.system(), query.notSavedBy(), query.zoom());
        return jdbc.query(BY_CELLS, (rs, rowNum) -> toGroup(rs), arguments(area,
                cells.cellSize(), cells.cellSize(), cells.minX(), cells.maxX(), cells.minY(), cells.maxY()));
    }

    @Override
    public List<PlaceMapItem> list(PlaceMapQuery query, int limit) {
        return jdbc.query(LIST, (rs, rowNum) -> toItem(rs), arguments(query, limit));
    }

    private static Object[] arguments(PlaceMapQuery query, Object... rest) {
        List<Object> values = new ArrayList<>(List.of(
                query.west(), query.south(), query.east(), query.north(),
                query.west(), query.east(), query.south(), query.north()));
        values.add(query.category());
        values.add(query.category());
        values.add(query.system());
        values.add(query.system());
        values.add(query.notSavedBy());
        values.addAll(List.of(rest));
        return values.toArray();
    }

    private static PlaceMapGroup toGroup(ResultSet rs) throws SQLException {
        PlaceCluster cluster = new PlaceCluster(
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                rs.getLong("cnt"),
                rs.getDouble("west"),
                rs.getDouble("south"),
                rs.getDouble("east"),
                rs.getDouble("north"));
        return new PlaceMapGroup(cluster, cluster.count() == 1 ? toItem(rs) : null);
    }

    private static PlaceMapItem toItem(ResultSet rs) throws SQLException {
        return new PlaceMapItem(
                rs.getObject("public_id", UUID.class),
                rs.getString("name"),
                rs.getString("address"),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                rs.getString("category"),
                rs.getString("source_type"));
    }
}

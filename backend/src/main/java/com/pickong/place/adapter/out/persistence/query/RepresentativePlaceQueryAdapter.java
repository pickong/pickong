package com.pickong.place.adapter.out.persistence.query;

import com.pickong.place.application.dto.PlaceMapItem;
import com.pickong.place.application.dto.RepresentativeCell;
import com.pickong.place.application.port.out.RepresentativePlaceQueryPort;
import com.pickong.place.domain.policy.MapCells;
import com.pickong.place.domain.policy.RepresentativeRanking;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 격자 칸마다 대표 장소 후보를 읽습니다. 값은 항상 바인딩합니다.
 * 측정과 다른 SQL과의 비교는 backend/scripts/map-eval/README.md에 있습니다.
 */
@Component
public class RepresentativePlaceQueryAdapter implements RepresentativePlaceQueryPort {

    /**
     * 읽는 장소가 수만 곳일 수 있어 장소마다 하는 계산을 줄였습니다.
     * <ul>
     *   <li>geography → geometry 변환은 spots에서 한 번만 합니다. OFFSET 0이 없으면 플래너가 spots를 펼쳐 쓰는 곳마다 다시 변환합니다.
     *   <li>세로 칸 번호는 로그 · 탄젠트 대신 칸 경계 위도({@link MapCells#rowEdgeLatitudes()})와 비교해 구합니다.
     *   <li>이름 · 주소는 뽑힌 장소만 읽습니다.
     * </ul>
     * edges는 double[] 그대로 바인딩합니다. 문자열로 보내고 SQL에서 형 변환하면 장소마다 배열을 다시 만들어 훨씬 느립니다.
     * &&는 float 정밀도라 옆 칸 장소가 섞일 수 있어 칸 번호로 다시 거릅니다.
     * saved_places는 savedplace 모듈 테이블이지만 query/ 아래 읽기 전용 SQL이라 허용합니다 (blueprint 6.1).
     */
    private static final String TOP_PER_CELL = """
            WITH spots AS (
              SELECT p.id, p.public_id, %s AS tier, p.location::geometry AS geom
                FROM places p
               WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL AND p.source_type = 'SYSTEM'
                 AND p.location::geometry && ST_MakeEnvelope(:west, :south, :east, :north, 4326)
                 AND (CAST(:category AS varchar) IS NULL OR p.category = :category)
                 AND p.id NOT IN (SELECT sp.place_id FROM saved_places sp WHERE sp.user_id = :viewerId)
              OFFSET 0
            ), cells AS (
              SELECT id, public_id, tier, floor(ST_X(geom) / :cellSize)::bigint AS x,
                     :minY - 1 + width_bucket(ST_Y(geom), :edges) AS y
                FROM spots
            ), ranked AS (
              SELECT id, tier, x, y, row_number() OVER (PARTITION BY x, y ORDER BY tier, public_id) AS place_rank
                FROM cells
               WHERE x BETWEEN :minX AND :maxX AND y BETWEEN :minY AND :maxY
            )
            SELECT r.x, r.y, r.tier, p.public_id, p.name, p.address, p.category, p.source_type,
                   ST_X(p.location::geometry) AS lng, ST_Y(p.location::geometry) AS lat
              FROM ranked r JOIN places p ON p.id = r.id
             WHERE r.place_rank <= :candidatesPerCell
             ORDER BY r.x, r.y, r.place_rank
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public RepresentativePlaceQueryAdapter(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<RepresentativeCell> topPerCell(
            MapCells cells, String category, long viewerId, RepresentativeRanking ranking) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("west", cells.west())
                .addValue("south", cells.south())
                .addValue("east", cells.east())
                .addValue("north", cells.north())
                .addValue("category", category)
                .addValue("viewerId", viewerId)
                .addValue("cellSize", cells.cellSize())
                .addValue("edges", cells.rowEdgeLatitudes())
                .addValue("minX", cells.minX())
                .addValue("maxX", cells.maxX())
                .addValue("minY", cells.minY())
                .addValue("maxY", cells.maxY())
                .addValue("candidatesPerCell", ranking.candidatesPerCell());
        Map<Cell, List<RepresentativeCell.Candidate>> found = new LinkedHashMap<>();
        jdbc.query(TOP_PER_CELL.formatted(tier(ranking, parameters)), parameters, rs -> {
            PlaceMapItem place = new PlaceMapItem(
                    rs.getObject("public_id", UUID.class),
                    rs.getString("name"),
                    rs.getString("address"),
                    rs.getDouble("lat"),
                    rs.getDouble("lng"),
                    rs.getString("category"),
                    rs.getString("source_type"));
            found.computeIfAbsent(new Cell(rs.getLong("x"), rs.getLong("y")), cell -> new ArrayList<>())
                    .add(new RepresentativeCell.Candidate(place, rs.getInt("tier")));
        });
        return found.values().stream().map(RepresentativeCell::new).toList();
    }

    /** 카테고리 → 등급을 SQL 식으로. 카테고리와 등급은 모두 바인딩하고, 정한 등급이 없으면 장소마다 계산하지 않도록 상수로 둡니다. */
    private static String tier(RepresentativeRanking ranking, MapSqlParameterSource parameters) {
        if (ranking.categoryTiers().isEmpty()) {
            return String.valueOf(RepresentativeRanking.DEFAULT_TIER);
        }
        StringBuilder sql = new StringBuilder("CASE p.category");
        int i = 0;
        for (Map.Entry<String, Integer> entry : ranking.categoryTiers().entrySet()) {
            sql.append(" WHEN :tierCategory").append(i).append(" THEN CAST(:tier").append(i).append(" AS int)");
            parameters.addValue("tierCategory" + i, entry.getKey()).addValue("tier" + i, entry.getValue());
            i++;
        }
        return sql.append(" ELSE ").append(RepresentativeRanking.DEFAULT_TIER).append(" END").toString();
    }

    private record Cell(long x, long y) {
    }
}

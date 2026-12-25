package com.pickong.place.adapter.out.persistence.query;

import com.pickong.place.application.dto.PlaceSearchItem;
import com.pickong.place.application.port.out.PlaceSearchQueryPort;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 이름 · 도로명주소로 공개 장소 찾기. 공개 장소는 지금 SYSTEM 장소뿐입니다(backend_blueprint 8.3 #6).
 * <p>인덱스 없이 공개 장소 전체를 훑습니다. 상가 정보를 적재해 장소가 수십만 곳이 되면 pg_trgm 인덱스를 검토합니다.
 */
@Component
public class PlaceSearchQueryAdapter implements PlaceSearchQueryPort {

    /** 장소 이름에서 공백(\s)을 모두 빼고 소문자로. PlaceSearchService.nameKey와 같은 규칙입니다. */
    private static final String NAME_KEY = "lower(regexp_replace(p.name, '\\s', '', 'g'))";

    private static final String SELECT = """
            SELECT p.public_id, p.name, p.address, p.region, p.category, p.source_type, p.visibility,
                   p.description, p.image_url,
                   ST_X(p.location::geometry) AS lng, ST_Y(p.location::geometry) AS lat
              FROM places p
             WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL
            """;

    private static final String BY_NAME = SELECT + """
               AND (strpos(%1$s, ?) > 0 OR (char_length(%1$s) >= 2 AND strpos(?, %1$s) > 0))
             ORDER BY (%1$s = ?) DESC, abs(char_length(%1$s) - char_length(?)), p.id
             LIMIT ?
            """.formatted(NAME_KEY);

    private static final String BY_ADDRESS = SELECT + """
               AND p.address = ?
             ORDER BY p.id
             LIMIT ?
            """;

    private final JdbcTemplate jdbc;

    public PlaceSearchQueryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<PlaceSearchItem> findByNameKey(String key, int limit) {
        return jdbc.query(BY_NAME, (rs, rowNum) -> toItem(rs), key, key, key, key, limit);
    }

    @Override
    public List<PlaceSearchItem> findByAddress(String address, int limit) {
        return jdbc.query(BY_ADDRESS, (rs, rowNum) -> toItem(rs), address, limit);
    }

    private static PlaceSearchItem toItem(ResultSet rs) throws SQLException {
        return new PlaceSearchItem(
                rs.getObject("public_id", UUID.class),
                rs.getString("name"),
                rs.getString("address"),
                rs.getString("region"),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                rs.getString("category"),
                rs.getString("source_type"),
                rs.getString("visibility"),
                rs.getString("description"),
                rs.getString("image_url"));
    }
}

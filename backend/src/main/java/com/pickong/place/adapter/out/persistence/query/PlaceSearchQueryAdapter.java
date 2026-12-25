package com.pickong.place.adapter.out.persistence.query;

import com.pickong.place.application.dto.PlaceSearchItem;
import com.pickong.place.application.port.out.PlaceSearchQueryPort;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 이름 · 도로명주소로 공개 장소 찾기. 공개 장소는 지금 SYSTEM 장소뿐입니다(backend_blueprint 8.3 #6).
 * <p>이름은 이미 있는 trigram GIN 인덱스 두 개로 찾습니다. 인덱스는 {@code LIKE} · {@code =} 연산자에만 쓰이고 {@code strpos}에는
 * 쓰이지 않으며, {@code OR} 한쪽이라도 인덱스를 못 쓰면 표 전체를 읽습니다. 그래서 두 방향을 모두 연산자로 비교합니다.
 * <ul>
 *   <li>장소 이름이 검색어를 포함: 자모 컬럼({@code ix_places_name_jamo_trgm})으로 후보를 고르고 {@code strpos}로 다시 확인합니다.
 *       trigram은 3글자부터라 공백 뺀 이름으로는 한글 두 글자({@code 치찌})를 못 찾지만, 자모로는 4글자입니다.
 *       자모로만 걸리는 이름({@code 가} → {@code 각})은 {@code strpos}가 뺍니다.</li>
 *   <li>검색어가 장소 이름을 포함: 검색어의 부분 문자열 중 하나와 이름이 같은지로 바꿔 봅니다({@code ix_places_name_compact_trgm}).</li>
 * </ul>
 * 인덱스가 도움이 안 되는 검색어({@link #canUseIndex})는 같은 조건으로 표 전체를 읽습니다. 찾는 장소와 순서는 어느 쪽이든 같습니다.
 * <p>주소는 같은지만 보므로 Hash 인덱스({@code ix_places_address_hash})를 씁니다.
 */
@Component
public class PlaceSearchQueryAdapter implements PlaceSearchQueryPort {

    /**
     * 부분 문자열로 찾는 검색어의 최대 길이. 부분 문자열 수는 길이의 제곱으로 늘어, 장소 5.6만 곳에서 약 70자부터 표 전체를
     * 읽는 것보다 느려집니다. 적재한 이름은 가장 긴 것이 37자입니다.
     */
    static final int MAX_INDEXED_KEY_LENGTH = 50;

    /** 인덱스로 찾을 수 있는 가장 짧은 자모 길이. trigram은 세 글자로 만듭니다. */
    private static final int MIN_TRIGRAM_LENGTH = 3;

    /** 검색어에 들어 있는지 보는 장소 이름의 최소 길이. 한 글자 이름은 너무 많은 검색어에 걸립니다. */
    private static final int MIN_NAME_LENGTH = 2;

    /**
     * 장소 이름에서 공백을 모두 빼고 소문자로. PlaceSearchService.nameKey와 같은 규칙입니다.
     * {@code ix_places_name_compact_trgm}의 식과 글자까지 같아야 인덱스가 쓰입니다.
     */
    private static final String NAME_KEY = "regexp_replace(lower(p.name), '\\s+', '', 'g')";

    private static final String SELECT = """
            SELECT p.public_id, p.name, p.address, p.region, p.category, p.source_type, p.visibility,
                   p.description, p.image_url,
                   ST_X(p.location::geometry) AS lng, ST_Y(p.location::geometry) AS lat
              FROM places p
             WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL
            """;

    /** 이름이 같은 곳, 이름 길이가 가까운 곳, 먼저 등록된 곳 순 */
    private static final String NEAREST_NAME = """
             ORDER BY (%1$s = ?) DESC, abs(char_length(%1$s) - char_length(?)), p.id
             LIMIT ?
            """.formatted(NAME_KEY);

    /**
     * 부분 문자열을 {@code ANY(?)}로 바로 넘기지 않는 이유: 플래너가 원소 수만큼 비용을 더해, 이름이 길면 인덱스를 두고 표 전체를 읽습니다.
     * 하위 쿼리로 감싸면 원소 수를 모르는 채로 계획해 항상 인덱스를 씁니다.
     */
    static final String BY_NAME = SELECT + """
               AND ((p.name_jamo LIKE '%%' || replace(replace(replace(place_name_jamo(?), '\\', '\\\\'), '%%', '\\%%'), '_', '\\_') || '%%'
                     AND strpos(%1$s, ?) > 0)
                    OR %1$s = ANY (ARRAY(SELECT unnest(?::text[]))))
            """.formatted(NAME_KEY) + NEAREST_NAME;

    /** BY_NAME과 같은 조건을 인덱스 없이 */
    private static final String BY_NAME_SCAN = SELECT + """
               AND (strpos(%1$s, ?) > 0 OR (char_length(%1$s) >= ? AND strpos(?, %1$s) > 0))
            """.formatted(NAME_KEY) + NEAREST_NAME;

    static final String BY_ADDRESS = SELECT + """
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
        if (!canUseIndex(key)) {
            return jdbc.query(BY_NAME_SCAN, (rs, rowNum) -> toItem(rs), key, MIN_NAME_LENGTH, key, key, key, limit);
        }
        return jdbc.query(BY_NAME, (rs, rowNum) -> toItem(rs), key, key, substrings(key), key, key, limit);
    }

    @Override
    public List<PlaceSearchItem> findByAddress(String address, int limit) {
        return jdbc.query(BY_ADDRESS, (rs, rowNum) -> toItem(rs), address, limit);
    }

    /**
     * 인덱스로 찾는 편이 빠른 검색어인지. trigram을 만들 수 없는 조각이 하나라도 있으면 그 조각마다 인덱스 전체를 훑어
     * 표를 한 번 읽는 것보다 느립니다. 그런 조각은 영문 · 숫자 두 글자({@code cu})와, 부호가 이어진 이름({@code co.,ltd})의 부호뿐인 부분입니다.
     */
    static boolean canUseIndex(String key) {
        int[] chars = key.codePoints().toArray();
        if (chars.length > MAX_INDEXED_KEY_LENGTH
                || Normalizer.normalize(key, Normalizer.Form.NFKD).codePoints().count() < MIN_TRIGRAM_LENGTH) {
            return false;
        }
        for (int i = 1; i < chars.length; i++) {
            if (!Character.isLetterOrDigit(chars[i - 1]) && !Character.isLetterOrDigit(chars[i])) {
                return false;
            }
        }
        return true;
    }

    /** 검색어 안에 들어 있을 수 있는 이름 전부 ({@link #MIN_NAME_LENGTH}자 이상, 중복 없이) */
    static String[] substrings(String key) {
        int[] chars = key.codePoints().toArray();
        Set<String> substrings = new LinkedHashSet<>();
        for (int from = 0; from < chars.length; from++) {
            for (int length = MIN_NAME_LENGTH; from + length <= chars.length; length++) {
                substrings.add(new String(chars, from, length));
            }
        }
        return substrings.toArray(String[]::new);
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

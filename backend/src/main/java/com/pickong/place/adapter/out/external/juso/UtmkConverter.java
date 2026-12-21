package com.pickong.place.adapter.out.external.juso;

import com.pickong.common.domain.GeoPoint;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * UTM-K(EPSG:5179, GRS80) 평면좌표 → WGS84(EPSG:4326) 위도 · 경도. 좌표계 변환은 PostGIS(ST_Transform)에 맡깁니다.
 * 결과가 한국 범위를 벗어나면 좌표계를 잘못 안 것이므로 버립니다. placeimport의 같은 변환과 규칙이 같습니다.
 */
@Component
class UtmkConverter {

    /** 행정안전부 좌표제공 API의 좌표계 (GRS80 UTM-K) */
    static final int UTMK = 5179;

    private static final String TRANSFORM = """
            SELECT ST_Y(p) AS lat, ST_X(p) AS lng
              FROM (SELECT ST_Transform(ST_SetSRID(ST_MakePoint(?, ?), %d), 4326) AS p) t
            """.formatted(UTMK);

    private final JdbcTemplate jdbc;

    UtmkConverter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @param x 좌표제공 API의 entX (동쪽 방향 m), y 좌표제공 API의 entY (북쪽 방향 m) */
    Optional<GeoPoint> toWgs84(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            return Optional.empty();
        }
        GeoPoint point = jdbc.queryForObject(TRANSFORM,
                (rs, rowNum) -> new GeoPoint(rs.getDouble("lat"), rs.getDouble("lng")), x, y);
        return point != null && inKorea(point) ? Optional.of(point) : Optional.empty();
    }

    /** 독도 · 마라도까지 넉넉히 포함한 범위 */
    static boolean inKorea(GeoPoint point) {
        return point.latitude() >= 32.5 && point.latitude() <= 39.5
                && point.longitude() >= 124.0 && point.longitude() <= 132.5;
    }
}

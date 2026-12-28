-- 대량 데이터 비교용. seed.sql까지 넣은 임시 DB를 복제한 DB에서 한 번 실행합니다. 개발 · 운영 DB에는 실행하지 않습니다.
--   psql -v total=100000 -v spread=1 : 같은 밀도로 다른 지역에 복사 (전국으로 데이터가 늘어난 경우. 측정 지역의 밀도는 그대로)
--   psql -v total=1000000 -v spread=0 : 같은 지역에 약 300m 안으로 흩어 복사 (측정 지역 자체가 빽빽해지는 최악의 경우)
-- 좌표가 같던 장소(같은 건물)는 복사본에서도 서로 좌표가 같습니다. 난수 대신 md5를 써서 늘 같은 결과입니다.
\set ON_ERROR_STOP on
BEGIN;
INSERT INTO places (public_id, name, address, location, category, source_type, visibility, region, country_code)
SELECT md5(p.id || ':' || c.n)::uuid, p.name, p.address,
       ST_SetSRID(ST_MakePoint(
           ST_X(p.location::geometry) + CASE :spread WHEN 1 THEN -3.0 * c.n ELSE (h.a - 0.5) * 0.006 END,
           ST_Y(p.location::geometry) + CASE :spread WHEN 1 THEN 0 ELSE (h.b - 0.5) * 0.006 END), 4326)::geography,
       p.category, p.source_type, p.visibility, p.region, p.country_code
  FROM (SELECT *, count(*) OVER () AS cnt FROM places WHERE source_type = 'SYSTEM') p
 CROSS JOIN LATERAL generate_series(1, ceil(:total / p.cnt::numeric)::int) AS c(n)
 CROSS JOIN LATERAL (SELECT ('x' || substr(d, 1, 7))::bit(28)::int / 268435456.0 AS a, ('x' || substr(d, 9, 7))::bit(28)::int / 268435456.0 AS b
                       FROM md5(ST_AsText(p.location) || ':' || c.n) AS d) AS h
 ORDER BY c.n, p.id
 LIMIT :total - (SELECT count(*) FROM places WHERE source_type = 'SYSTEM');
COMMIT;
VACUUM ANALYZE places;
SELECT count(*) AS system_places FROM places WHERE source_type = 'SYSTEM';

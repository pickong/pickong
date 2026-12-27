-- _spots와 같은 결과를 더 적은 계산으로 구합니다
-- 1) 좌표를 한 번만 꺼냄(OFFSET 0으로 합쳐지지 않게) 2) 칸 번호로 거르므로 좌표 BETWEEN을 뺌
-- 3) 줄마다 로그 · 탄젠트를 계산하는 대신, 미리 구한 칸 경계 위도(:lats)에서 칸 번호를 찾음
spots AS (
SELECT p.id, p.public_id, p.category, p.location::geometry AS geom
  FROM places p
 WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL
   AND p.location::geometry && ST_MakeEnvelope(:west, :south, :east, :north, 4326)
   AND (CAST(:category AS varchar) IS NULL OR p.category = :category)
   AND p.source_type = 'SYSTEM'
   AND p.id NOT IN (SELECT sp.place_id FROM saved_places sp WHERE sp.user_id = CAST(:viewer AS bigint))
OFFSET 0), cells AS (
SELECT * FROM (
  SELECT id, public_id, category, ST_X(geom) AS lng, ST_Y(geom) AS lat, floor(ST_X(geom) / :cell)::int AS x,
         :miny - 1 + width_bucket(ST_Y(geom), CAST(:lats AS float8[])) AS y FROM spots) c
 WHERE x BETWEEN :minx AND :maxx AND y BETWEEN :miny AND :maxy
)

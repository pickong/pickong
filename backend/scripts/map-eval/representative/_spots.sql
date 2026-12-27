-- 걸친 칸 전체의 공개 SYSTEM 장소. 조건은 PlaceMapQueryAdapter의 WHERE_IN_BOUNDS와 같습니다
spots AS (
SELECT p.id, p.public_id, p.category, ST_X(p.location::geometry) AS lng, ST_Y(p.location::geometry) AS lat
  FROM places p
 WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL
   AND p.location::geometry && ST_MakeEnvelope(:west, :south, :east, :north, 4326)
   AND ST_X(p.location::geometry) BETWEEN :west AND :east
   AND ST_Y(p.location::geometry) BETWEEN :south AND :north
   AND (CAST(:category AS varchar) IS NULL OR p.category = :category)
   AND p.source_type = 'SYSTEM'
   AND p.id NOT IN (SELECT sp.place_id FROM saved_places sp WHERE sp.user_id = CAST(:viewer AS bigint))
), cells AS (
SELECT * FROM (
  SELECT s.*, floor(lng / :cell)::int AS x, floor(degrees(ln(tan(radians(45 + lat / 2)))) / :cell)::int AS y FROM spots s) c
 WHERE x BETWEEN :minx AND :maxx AND y BETWEEN :miny AND :maxy
)

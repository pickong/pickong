-- 칸마다 따로 인덱스로 읽어 순위 상위 :n곳. 칸 수만큼 인덱스를 다시 찾습니다
WITH picked AS (
SELECT gx.x, gy.y, t.id, t.rn
  FROM generate_series(CAST(:minx AS int), CAST(:maxx AS int)) AS gx(x)
 CROSS JOIN generate_series(CAST(:miny AS int), CAST(:maxy AS int)) AS gy(y)
 CROSS JOIN LATERAL (
   SELECT p.id, row_number() OVER (ORDER BY {{rank}}, p.id) AS rn
     FROM places p
    WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL
      AND p.location::geometry && ST_MakeEnvelope(
            gx.x * :cell - 1e-9, 2 * degrees(atan(exp(radians(gy.y * :cell)))) - 90 - 1e-9,
            (gx.x + 1) * :cell + 1e-9, 2 * degrees(atan(exp(radians((gy.y + 1) * :cell)))) - 90 + 1e-9, 4326)
      AND floor(ST_X(p.location::geometry) / :cell)::int = gx.x
      AND floor(degrees(ln(tan(radians(45 + ST_Y(p.location::geometry) / 2)))) / :cell)::int = gy.y
      AND (CAST(:category AS varchar) IS NULL OR p.category = :category)
      AND p.source_type = 'SYSTEM'
      AND p.id NOT IN (SELECT sp.place_id FROM saved_places sp WHERE sp.user_id = CAST(:viewer AS bigint))
    ORDER BY {{rank}}, p.id LIMIT :n) t)
{{detail}}

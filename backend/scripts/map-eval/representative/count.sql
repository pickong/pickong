-- A. 지금의 숫자 묶음 (PlaceMapQueryAdapter.BY_CELLS)
WITH {{spots}}, groups AS (
SELECT count(*) AS cnt, CASE count(*) WHEN 1 THEN min(lng) ELSE round(avg(lng)::numeric, 7) END AS lng,
       CASE count(*) WHEN 1 THEN min(lat) ELSE round(avg(lat)::numeric, 7) END AS lat,
       min(lng) AS west, min(lat) AS south, max(lng) AS east, max(lat) AS north, min(id) AS first_id
  FROM cells GROUP BY x, y)
SELECT g.cnt, g.lng, g.lat, g.west, g.south, g.east, g.north, p.public_id, p.name, p.address, p.category, p.source_type
  FROM groups g LEFT JOIN places p ON g.cnt = 1 AND p.id = g.first_id
 ORDER BY g.first_id

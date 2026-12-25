-- 칸마다 :n곳. 칸의 모든 id를 순위대로 배열로 모은 뒤 앞에서 :n개를 자릅니다
WITH {{spots}}, grouped AS (
SELECT x, y, (array_agg(id ORDER BY {{rank}}, id))[1:CAST(:n AS int)] AS ids FROM cells GROUP BY x, y), picked AS (
SELECT g.x, g.y, u.id, u.rn FROM grouped g CROSS JOIN LATERAL unnest(g.ids) WITH ORDINALITY AS u(id, rn))
{{detail}}

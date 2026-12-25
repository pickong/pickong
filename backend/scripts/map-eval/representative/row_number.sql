-- 칸마다 :n곳. 칸별로 순위 번호를 매기고 :n번까지 남깁니다
WITH {{spots}}, picked AS (
SELECT * FROM (SELECT x, y, id, row_number() OVER (PARTITION BY x, y ORDER BY {{rank}}, id) AS rn FROM cells) r WHERE rn <= :n)
{{detail}}

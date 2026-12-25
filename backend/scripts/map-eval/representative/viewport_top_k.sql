-- B. 화면(요청 범위) 전체에서 순위가 높은 :n곳
WITH {{spots}}, picked AS (
SELECT id, x, y, row_number() OVER (ORDER BY {{rank}}, id) AS rn FROM cells
 WHERE lng BETWEEN :vwest AND :veast AND lat BETWEEN :vsouth AND :vnorth
 ORDER BY {{rank}}, id LIMIT :n)
{{detail}}

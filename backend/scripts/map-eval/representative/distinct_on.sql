-- 칸마다 1곳만. (칸, 순위)로 정렬한 뒤 칸마다 첫 줄을 남깁니다
WITH {{spots}}, picked AS (
SELECT DISTINCT ON (x, y) x, y, id, 1 AS rn FROM cells ORDER BY x, y, {{rank}}, id)
{{detail}}

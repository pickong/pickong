-- 칸마다 1곳만. 정렬 없이 해시 집계로 (순위, public_id)의 최솟값을 구합니다. PG 16에는 min(uuid)가 없어 배열로 비교합니다
WITH {{spots}}, best AS (
SELECT x, y, min(ARRAY[{{rank}}, public_id]) AS m FROM cells GROUP BY x, y), picked AS (
SELECT b.x, b.y, p.id, 1 AS rn FROM best b JOIN places p ON p.public_id = b.m[2])
{{detail}}

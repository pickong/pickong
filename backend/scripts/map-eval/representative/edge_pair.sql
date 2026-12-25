-- 칸 전체의 :n곳 + 요청 범위 안에서 1위인 곳(같으면 한 번만). 가장자리 칸이 비지 않게 서버가 고릅니다
WITH {{spots}}, ranked AS (
SELECT x, y, id, in_view, row_number() OVER (PARTITION BY x, y ORDER BY rnk, id) AS rn,
       row_number() OVER (PARTITION BY x, y, in_view ORDER BY rnk, id) AS view_rn
  FROM (SELECT *, {{rank}} AS rnk, lng BETWEEN :vwest AND :veast AND lat BETWEEN :vsouth AND :vnorth AS in_view FROM cells) c), picked AS (
SELECT x, y, id, rn FROM ranked WHERE rn <= :n OR (in_view AND view_rn = 1))
{{detail}}

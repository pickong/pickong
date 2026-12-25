-- 지도 조회 측정용 데이터. 빈 임시 DB에 스키마와 매장 장소(scripts/store-places)를 넣은 뒤 한 번 실행합니다.
-- 개발 · 운영 DB에는 실행하지 않습니다. 장소는 md5(id) 순서로 골라 다시 실행해도 같은 곳이 뽑힙니다.
\set ON_ERROR_STOP on
BEGIN;

INSERT INTO users (id, username, email, status) OVERRIDING SYSTEM VALUE VALUES
    (900001, 'map_eval_saver',  'map-eval-saver@example.com',  'ACTIVE'),  -- 저장한 장소가 있는 회원
    (900002, 'map_eval_plain',  'map-eval-plain@example.com',  'ACTIVE'),  -- 비교용: 저장한 장소가 없는 회원
    (900003, 'map_eval_poster', 'map-eval-poster@example.com', 'ACTIVE');  -- 게시물 작성자

INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
SELECT u.id, t.id, now() FROM users u CROSS JOIN terms t WHERE u.id BETWEEN 900001 AND 900003;

CREATE TEMP TABLE eval_region (name text, lng float8, lat float8);
INSERT INTO eval_region VALUES
    ('성수', 127.0525, 37.5446), ('강남역', 127.0276, 37.4979), ('홍대', 126.9236, 37.5563), ('잠실', 127.1001, 37.5133),
    ('명동', 126.9850, 37.5636), ('대전둔산', 127.3849, 36.3515), ('대전신탄진', 127.4283, 36.4503), ('대전외곽', 127.50, 36.28);

-- 지역 중심에서 약 1km 안의 장소 중 22곳: 1~12 저장, 11~22 게시물 (11 · 12는 저장 + 게시물)
CREATE TEMP TABLE eval_pick AS
SELECT r.name, p.id, row_number() OVER (PARTITION BY r.name ORDER BY md5(p.id::text)) AS n
  FROM eval_region r
  JOIN places p ON p.source_type = 'SYSTEM'
   AND p.location::geometry && ST_MakeEnvelope(r.lng - 0.011, r.lat - 0.009, r.lng + 0.011, r.lat + 0.009, 4326);
DELETE FROM eval_pick WHERE n > 22;

INSERT INTO saved_places (user_id, place_id, source_type) SELECT 900001, id, 'SEARCH' FROM eval_pick WHERE n <= 12
ON CONFLICT DO NOTHING;

INSERT INTO feeds (id, user_id, content, visibility) OVERRIDING SYSTEM VALUE
SELECT 900000 + row_number() OVER (ORDER BY name), 900003, 'map-eval ' || name, 'PUBLIC' FROM eval_region;
INSERT INTO feed_places (feed_id, place_id)
SELECT f.id, e.id FROM eval_pick e JOIN feeds f ON f.content = 'map-eval ' || e.name WHERE e.n >= 11;

-- 공개 범위 확인용: 지역마다 비공개 내 장소 한 곳. 다른 회원의 지도 응답에 나오면 안 됩니다.
INSERT INTO places (name, location, category, source_type, visibility, owner_id)
SELECT 'map-eval 비공개 ' || name, ST_SetSRID(ST_MakePoint(lng, lat), 4326)::geography, 'ETC', 'CUSTOM', 'PRIVATE', 900003 FROM eval_region;

COMMIT;
ANALYZE;
SELECT name, count(*) FILTER (WHERE n <= 12) AS saved, count(*) FILTER (WHERE n >= 11) AS feed FROM eval_pick GROUP BY name ORDER BY name;

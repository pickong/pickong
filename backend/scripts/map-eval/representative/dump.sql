-- 방식 비교(representativeEval.test.ts)가 읽는 장소 목록. 한 줄에 JSON 하나
SELECT json_build_object('id', p.public_id, 'name', p.name, 'address', coalesce(p.address, ''), 'category', p.category,
       'lng', ST_X(p.location::geometry), 'lat', ST_Y(p.location::geometry),
       'saved', EXISTS (SELECT 1 FROM saved_places s WHERE s.place_id = p.id AND s.user_id = 900001),
       'feed', EXISTS (SELECT 1 FROM feed_places f WHERE f.place_id = p.id))
  FROM places p WHERE p.source_type = 'SYSTEM' AND p.visibility = 'PUBLIC' AND p.deleted_at IS NULL ORDER BY p.id;

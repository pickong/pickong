-- 링크 가져오기의 건물 찾기(PlaceSearchQueryAdapter.findByAddress)는 주소가 같은지만 봅니다.
-- 같은 값 비교만 필요해 Hash 인덱스를 씁니다. 한글 주소를 정렬하지 않아 B-tree보다 만들기와 상가 정보 적재가 빠릅니다.
-- 앞부분 일치 · 범위 · 정렬에는 쓰이지 않습니다. 그런 검색이 생기면 인덱스를 따로 둡니다.
CREATE INDEX ix_places_address_hash ON places USING hash (address);

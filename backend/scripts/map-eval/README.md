# 지도 조회 측정

지도 화면(`/map`)의 SYSTEM · 게시물 · 저장 장소 표시를 같은 조건에서 반복해 잽니다. 수정 전후를 비교할 때 씁니다.
빈 임시 DB에서만 실행합니다. 개발 · 운영 DB에 `seed.sql`을 넣지 않습니다.

## 준비

```bash
# 1. 임시 DB
docker run -d --name pickong-map-eval -e POSTGRES_DB=pickong -e POSTGRES_USER=pickong -e POSTGRES_PASSWORD=pickong \
  -p 127.0.0.1:55432:5432 postgis/postgis:16-3.5

# 2. 백엔드 (스키마는 Flyway가 만듭니다). backend/.env를 읽지 않도록 빈 폴더에서 jar를 실행합니다
(cd backend && ./gradlew bootJar)
JAR=$PWD/backend/build/libs/pickong-backend-0.0.1-SNAPSHOT.jar
export MAP_EVAL_JWT_SECRET=<측정용으로 정한 32자 이상 값>
(cd "$(mktemp -d)" && DB_URL=jdbc:postgresql://127.0.0.1:55432/pickong DB_USERNAME=pickong DB_PASSWORD=pickong \
  JWT_SECRET=$MAP_EVAL_JWT_SECRET COOKIE_SECURE=false SERVER_PORT=8099 java -jar "$JAR")

# 3. 매장 장소 적재 → 측정용 회원 · 저장 · 게시물
DB_CONTAINER=pickong-map-eval bash backend/scripts/store-places/load.sh
docker exec -i pickong-map-eval psql -U pickong -q < backend/scripts/map-eval/seed.sql
```

## 실행

```bash
cd frontend
MAP_EVAL_URL=http://localhost:8099 MAP_EVAL_OUT=<결과 폴더> npx vitest run map/_lib/mapEval
```

`MAP_EVAL_URL`이 없으면 이 테스트는 건너뜁니다(CI 포함). 끝나면 `docker rm -f pickong-map-eval`로 임시 DB를 지웁니다.

## 조건과 결과

| 항목 | 값 |
| --- | --- |
| 지역 | 성수 · 강남역 · 홍대 · 잠실 · 명동 · 대전둔산 · 대전신탄진 · 대전외곽 (좌표는 `mapEval.test.ts`) |
| 줌 | 12 ~ 17 (GL 기준) |
| 지도 크기 | 480×594 · 390×594 · 480×830 · 360×390 |
| 필터 | 카테고리 전체, 표시 범위 전체(ALL) |
| 이동 | 오른쪽 1/4 화면, 아래 1/4 화면, 한 단계 확대 |

- `views.json` · `views-summary.json`: 마커 수, 겹침, 이동 · 확대 뒤 남은 마커, 중복 표시, 저장 장소가 숫자에 다시 세어진 수, 이동하면 숫자가 바뀐 칸
- `cell-sizes.json`: 같은 줌 · 같은 화면 크기에서 위치 2,000곳의 묶음 칸 크기(px)
- `requests.json` · `requests-summary.json`: 응답 시간과 크기. 실행한 컴퓨터의 값이라 운영 속도가 아닙니다

브라우저와 네이버 지도를 쓰지 않는 **오프라인 재현**입니다. 요청은 실제 백엔드로 보내고 화면이 쓰는 함수로 마커를 계산하지만,
화면 위치는 512px 타일 식으로 계산합니다.

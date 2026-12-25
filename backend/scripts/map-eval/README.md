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

줌 12~16을 예전 숫자 묶음(`cluster`, `GET /places?zoom=`)과 지금 화면이 쓰는 대표 장소(`representative`, `GET /places/representatives`)로 각각 그려, 저장 · 게시물 마커까지 같은 조건에서 비교합니다.
표시율(`coverage`)까지 재려면 아래 `dump.sql`로 만든 파일을 `MAP_EVAL_DUMP`로 넘깁니다. 대량 DB에는 덤프를 쓰지 않습니다.

`MAP_EVAL_URL`이 없으면 이 테스트는 건너뜁니다(CI 포함). 끝나면 `docker rm -f pickong-map-eval`로 임시 DB를 지웁니다.

## 조건과 결과

| 항목 | 값 |
| --- | --- |
| 지역 | 성수 · 강남역 · 홍대 · 잠실 · 명동 · 대전둔산 · 대전신탄진 · 대전외곽 (좌표는 `mapEval.test.ts`) |
| 줌 | 12 ~ 17 (GL 기준) |
| 지도 크기 | 480×594 · 390×594 · 480×830 · 360×390 |
| 필터 | 카테고리 전체, 표시 범위 전체(ALL) |
| 이동 | 오른쪽 1/4 화면, 아래 1/4 화면, 한 단계 확대 |

- `views-<방식>.json` · `views-summary-<방식>.json`: 마커 수, 겹침, 장소가 있는 칸 중 마커가 보이는 비율, 확대한 뒤 건물 핀에 들어가거나 없어진 대표 장소, 이동 · 확대 뒤 남은 마커, 중복 표시, 저장 장소가 숫자에 다시 세어진 수, 이동하면 숫자가 바뀐 칸
- `cell-sizes.json`: 같은 줌 · 같은 화면 크기에서 위치 2,000곳의 묶음 칸 크기(px)
- `requests.json` · `requests-summary.json`: 두 방식의 응답 시간과 크기(원본 · gzip). 실행한 컴퓨터의 값이라 운영 속도가 아닙니다

브라우저와 네이버 지도를 쓰지 않는 **오프라인 재현**입니다. 요청은 실제 백엔드로 보내고 화면이 쓰는 함수로 마커를 계산하지만,
화면 위치는 512px 타일 식으로 계산합니다.

## 격자 대표 장소 비교 실험

숫자 묶음 대신 칸마다 대표 장소를 고르는 방식을 비교합니다. 서비스 방식을 정하려고 한 실험이고, 서비스에 들어간 것은 `row_number-fast`(`RepresentativePlaceQueryAdapter`)입니다.
아래 `MapEvalServer`의 값은 실험용 조회의 값이라 서비스 API의 값과 구분합니다.
순위는 고정 값(`public_id` 또는 md5)이라 인기와 관계없습니다. 위 1~3번(임시 DB · 데이터)을 마친 뒤 실행합니다.

```bash
# 대량 데이터 DB (백엔드를 끈 상태에서 복제)
P="docker exec -i pickong-map-eval psql -U pickong"
for d in s100k s1m d1m; do $P -qc "CREATE DATABASE $d TEMPLATE pickong"; done            # bash에서 실행
$P -d s100k -v total=100000  -v spread=1 < backend/scripts/map-eval/scale.sql   # 전국으로 늘어남(측정 지역 밀도 그대로)
$P -d s1m   -v total=1000000 -v spread=1 < backend/scripts/map-eval/scale.sql
$P -d d1m   -v total=1000000 -v spread=0 < backend/scripts/map-eval/scale.sql   # 같은 지역이 약 18배 빽빽해짐(최악)

# SQL 비교: 결과가 서로 같은지 · 지연 시간(pgbench) · 실행 계획
cd backend/scripts/map-eval/representative
node sqlBench.mjs verify pickong <결과 폴더>
node sqlBench.mjs bench pickong <결과 폴더> all 20
node sqlBench.mjs explain pickong <결과 폴더>

# 고르는 방식 비교 (오프라인 재현)
docker exec -i pickong-map-eval psql -U pickong -qAt < backend/scripts/map-eval/representative/dump.sql > dump.jsonl
cd frontend && MAP_EVAL_DUMP=<dump.jsonl> MAP_EVAL_OUT=<결과 폴더> npx vitest run map/_lib/representativeEval

# 실제 Spring API: 테스트 소스의 MapEvalServer(실제 앱 + 실험용 조회 GET /places/eval-representatives)를 띄운 뒤
# 위 명령에 MAP_EVAL_URL · MAP_EVAL_JWT_SECRET을 더해 다시 실행합니다. 대량 DB에서는 MAP_EVAL_SCALED=1

# 서비스 API가 계산과 같은 후보를 같은 순서로 돌려주는지 (일반 앱을 띄운 상태에서)
MAP_EVAL_SERVICE=1 MAP_EVAL_URL=http://localhost:8099 MAP_EVAL_DUMP=<dump.jsonl> MAP_EVAL_OUT=<결과 폴더> \
  npx vitest run map/_lib/representativeEval -t "서비스 API"
```

- `sqlBench.mjs`의 방식 이름은 `파일[-fast][@순위][:칸마다 개수]`입니다. `-fast`는 좌표 변환과 로그 계산을 줄인 조회(`_spots_fast.sql`)입니다.
- pgbench 시간은 연결 하나로 SQL만 잰 값이고 계획 시간이 들어 있습니다. EXPLAIN은 매번 새 연결이라 계획 시간에 PostGIS를 처음 읽는 시간이 섞입니다.

## SYSTEM 장소 디자인 비교 (A · B · C · D)

지금 디자인(A), 작은 아이콘 + 겹침 방지(B), B + 줌별 간격(C), C에서 줌 12~15만 더 촘촘한 것(D)을 같은 화면에서 비교합니다. C를 개수 · 면적 제한으로 바꾼 두 방식도 함께 잽니다.

```bash
cd frontend && MAP_EVAL_URL=http://localhost:8099 MAP_EVAL_DUMP=<dump.jsonl> MAP_EVAL_OUT=<결과 폴더> \
  npx vitest run map/_lib/mapEval -t "디자인별"
```

- `designs-summary.json`: `oldCircle`은 Phase 2와 같은 기준(원끼리만, 이름표 제외, 화면별 비율의 평균), 나머지 겹침은 아이콘 · 이름표 사각형 기준(전체 마커에서의 비율)이라 서로 비교하지 않습니다. `systemAny`는 SYSTEM 장소가 다른 무엇과든 겹친 비율입니다.
- 글자 폭은 어림값입니다. 실제 글꼴로 잰 값은 개발 서버(`npm run dev`)의 지도 오른쪽 위 A · B · C · D1 · D2 · D3으로 확인합니다. D1~D3은 이름 글자의 색 · 크기 · 굵기만 다르고 아이콘 자리는 같아 따로 재지 않습니다.

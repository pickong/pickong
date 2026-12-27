# 지도 조회 측정

지도 화면(`/map`)의 SYSTEM 대표 장소 조회를 같은 조건에서 반복해 잽니다. 조회 방식이나 순위를 바꾸기 전후를 비교할 때 씁니다.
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

끝나면 `docker rm -f pickong-map-eval`로 임시 DB를 지웁니다.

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

## 화면 표시 비교 (끝난 실험)

숫자 묶음과 대표 장소의 화면 비교, 마커 디자인 비교(A · B · C · D-1~3)는 결정이 끝나 저장소에서 지웠습니다.
측정 코드(`mapEval.test.ts`)와 디자인 전환은 커밋 `a0883e71`에 있습니다.

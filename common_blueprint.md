# 찜콩 (Pickong) — Common Blueprint

> 당신의 마침표. 누군가의 "따옴표"가 됩니다
> 취향과 경험이 쌓이는 소셜 지도

프론트엔드와 백엔드가 **함께 따르는** 설계 문서입니다.
각 영역의 폴더 구조와 계층 규칙은 영역별 문서에 있습니다.

| 문서 | 내용 |
| --- | --- |
| **common_blueprint.md** (이 문서) | 설계 기준, 저장소 구조, 기술 스택, 핵심 사용자 흐름, API 계약, 용어, 보류 범위, 기능 정리 |
| [frontend_blueprint.md](frontend_blueprint.md) | Next.js 폴더 구조, 계층 의존 규칙, Server/Client 구분, 상태 관리, 라우트 맵, 프론트 도메인 모델 |
| [backend_blueprint.md](backend_blueprint.md) | Spring Boot 헥사고날 구조, 모듈 구성, 의존 규칙, 영속성·보안·비동기 작업 |
| [AGENT.md](AGENT.md) | 브랜치 · 커밋 · PR · 리뷰 규칙 |
| ERD · API 명세서 (팀 공유 문서) | 테이블과 엔드포인트의 기준 |

**문서 우선순위:** 기획서(`찜콩_기획서.pdf`) → ERD · API 명세서 → 이 blueprint 문서들.
blueprint가 ERD·명세서와 다르면 임의로 맞추지 않고 팀에서 정한 뒤 양쪽을 같은 PR에서 고칩니다.

---

## 1. 설계 기준

**사람이 직접 개발하고 오래 유지보수하기 좋은 구조.** 초기 5명이 협업하고, 이후 기능이 계속 늘어나는 상황을 가정합니다.
패턴을 적용하는 것 자체는 목적이 아닙니다. 모든 규칙은 "이 코드를 바꿀 때 어디까지 영향이 가는가"를 줄이기 위해 존재합니다.

- 기능(도메인) 단위로 코드를 묶어서 담당자별로 병렬 개발합니다.
- 의존 방향은 한쪽으로만 흐르게 하고, 규칙은 리뷰가 아닌 도구(ESLint, ArchUnit)로 검사합니다.
- 외부 시스템(지도 SDK, 결제, LLM, 파일 저장소)은 경계 한 곳에 가두고, 바꿀 때 그 경계 안쪽만 수정합니다.
- 비어 있는 폴더나 쓰지 않는 추상화를 미리 만들지 않습니다.

---

## 2. 저장소 구조

```
pickong/
├── README.md                    저장소 안내 · 실행 방법
├── AGENT.md                     공통 개발 규칙 (브랜치 · 커밋 · PR)
├── common_blueprint.md          프론트·백엔드 공통 설계 (이 문서)
├── frontend_blueprint.md        프론트엔드 설계
├── backend_blueprint.md         백엔드 설계
├── .gitignore · .editorconfig   공통 설정
├── compose.yml                  컨테이너 베이스 (로컬: compose.override.yml · compose.backend.yml, 운영: compose.prod.yml)
├── .env.prod.example            운영 compose가 읽는 값 (서버에서 .env로 복사)
├── deploy/                      운영 서버: nginx/(proxy: /api/v1/ws → 백엔드, 나머지 → 프론트) · deploy.sh(배포 스크립트)
├── .github/workflows/           PR 검사(ci-backend · ci-frontend) · main 자동 배포(deploy)
├── frontend/                    Next.js (App Router) · TypeScript · Tailwind
└── backend/                     Spring Boot 4.1 · Java 21 · Gradle
```

---

## 3. 기술 스택

| 영역 | 선택 | 자세히 |
| --- | --- | --- |
| 프론트엔드 | Next.js 16 (App Router) · React · TypeScript strict · Tailwind CSS · TanStack Query | [frontend_blueprint.md](frontend_blueprint.md) 0장 |
| 백엔드 | Spring Boot (버전 확정 필요) · Java 21 · Gradle 9.8 · 모듈러 모놀리스 + 헥사고날 | [backend_blueprint.md](backend_blueprint.md) 0장 · 8.7 |
| DB | PostgreSQL + PostGIS (`GEOGRAPHY(Point, 4326)`, GiST 인덱스) | |
| 파일 저장소 | Supabase Storage (S3 호환 API, Presigned URL 업로드 · 서명 GET) | 나중에 AWS S3로 이전(설정값만 바꿈). 버킷: `public-images`(공개) · `feed-images` · `dm-images`(비공개) |
| 실시간 | WebSocket + STOMP, 서버 간 전달은 Redis Pub/Sub | DM · 그룹 채팅. 계약은 5.9, 서버 구조는 [backend_blueprint.md](backend_blueprint.md) 5.4 |
| 지도 · 장소 | Kakao Maps JS SDK (프론트), Kakao 로컬 API (백엔드 프록시) | REST 키는 백엔드에만 둠 |
| 소셜 로그인 | 카카오 · Google OAuth2 (Spring Security) | 이메일 · 아이디 + 비밀번호 로그인과 일반 회원가입은 지원하지 않음 |
| 결제 | PG 연동 예정 (지금은 테스트 결제) | 제공자 확정 필요 |
| AI 링크 추출 | Gemini API (`gemini-3.5-flash-lite`, 무료 플랜), 본문 수집은 Jsoup, 주소 → 좌표는 행정안전부 도로명주소 API(검색 + 좌표제공, 무료) | 키는 백엔드 `GEMINI_API_KEY`에만. 실행 기록은 `import_extraction_runs`. 계약은 5.18 |
| API 문서 | springdoc OpenAPI (`/v3/api-docs`, `/swagger-ui.html`) | 프론트는 이 스펙으로 DTO 타입 생성 가능 |

---

## 4. 핵심 사용자 흐름

```
발견 → 저장 → 계획 → 방문 → 공유
```

| 단계 | 화면 |
| --- | --- |
| 발견 | 피드, 탐색, 공개 컬렉션, 외부 링크 가져오기 |
| 저장 | 게시물·장소·컬렉션의 "찜" 버튼, 링크 추출 결과 일괄 저장 |
| 계획 | 일정 편집 (순서 정하기 · 예약 있는 곳만 고정 시간) |
| 방문 | 방문 예정/완료 표시 |
| 공유 | 게시물 작성, 컬렉션·일정 공개 |

---

## 5. API 계약 (프론트 ↔ 백엔드)

엔드포인트 목록과 요청·응답 필드는 **API 명세서**가 기준입니다. 이 장은 모든 API에 공통으로 적용되는 형식을 정합니다.

### 5.1 경로

| 종류 | 경로 |
| --- | --- |
| REST API | `/api/v1/**` |
| 관리자 API | `/api/v1/admin/**` (회원과 별개인 관리자 계정으로 접근) |
| 소셜 로그인 시작 · 콜백 | `/api/v1/auth/oauth2/authorization/{provider}`, `/api/v1/auth/oauth2/callback/{provider}` (`kakao` · `google`) |
| WebSocket (STOMP) | 연결 `/api/v1/ws`(SockJS 없음), 보내기 `/app/**`, 받기 `/user/queue/**` (5.9) |
| 상태 확인 · 문서 | `/actuator/health`, `/swagger-ui.html`, `/v3/api-docs` |

- 브라우저는 같은 도메인의 `/api/*`로 요청하고, Next의 rewrites가 백엔드로 전달합니다. CORS 설정이 필요 없고 httpOnly 쿠키를 그대로 씁니다.
- 소셜 로그인 경로는 Spring 기본값(`/oauth2/**`, `/login/oauth2/**`) 대신 `/api/v1/auth/oauth2/**`에 둡니다. 같은 rewrites를 타서 콜백에서 내려준 쿠키가 프론트 도메인에 저장되고, 프론트의 `/login` 페이지와도 겹치지 않습니다. 제공자 콘솔에 등록하는 Redirect URI도 프론트 도메인 기준입니다 (예: `https://{프론트 도메인}/api/v1/auth/oauth2/callback/kakao`).
- **WebSocket은 Next rewrites를 거치지 않습니다.** Next는 WebSocket 업그레이드 요청을 전달하지 않기 때문입니다. 로컬은 백엔드(`ws://localhost:8080/api/v1/ws`)로 바로 연결하고(쿠키는 포트를 구분하지 않아 같은 쿠키가 실립니다), 운영은 프론트 도메인의 `/api/v1/ws`를 리버스 프록시가 백엔드로 전달합니다. 백엔드는 프론트 주소에서 온 핸드셰이크(Origin)만 받습니다. 경로가 `/ws`가 아닌 이유는 백엔드의 서블릿 경로가 `/api/v1`이기 때문이고(STOMP 엔드포인트도 그 아래에 열림), 덕분에 REST와 같은 보안 설정 · 프록시 규칙(`/api/v1/**`)을 함께 씁니다.
- **URL에는 DB 테이블 이름이 아니라 화면 용어를 씁니다.** 예: 게시물 테이블은 `posts`지만 경로는 `/feeds`입니다 (6장 용어표).

> **현재 부분 연동:** 프론트와 mock도 `/api/v1/**`를 사용합니다. `BACKEND_URL` 설정 시 `frontend/next.config.ts`의 `BACKEND_PATHS`에 있는 경로를 백엔드로 전달합니다. 저장 장소 목록, 회원 제보 접수와 관리자 제보 심사는 모두 같은 백엔드로 갑니다. 기타 경로와 회원 지도 조회는 [Frontend Blueprint의 실행 모드](frontend_blueprint.md)의 라우팅 규칙을 따릅니다. 관리자 API의 현재 계약은 5.8에 기록합니다. 회원용 게시물 API의 Long ID와 공개 UUID 통합 등 나머지 연동 범위는 별도 협의하며, 아직 전환하지 않은 화면을 실제 백엔드 연동 완료로 취급하지 않습니다.

### 5.2 오류 응답

```json
{ "status": 404, "code": "FEED_NOT_FOUND", "message": "사용자에게 보여 줄 문장" }
```

- HTTP 상태 코드와 `code`(대문자 스네이크)로 분기하고, 프론트는 `message`를 그대로 표시합니다. `status`는 HTTP 상태와 같은 값입니다(기존 응답 · 테스트 호환).
- 백엔드 오류 코드는 모듈마다 `ErrorCode`를 구현한 enum으로 둡니다 (`FeedErrorCode`, 공통은 `CommonErrorCode`).
- 입력값 검증 실패는 400 + `code: "INVALID_INPUT"`. 필드별 오류가 필요하면 `errors: [{ "field", "message" }]`를 추가합니다 (제안).
- 모든 오류는 이 형식으로 나갑니다. 업무 오류(`BusinessException`)뿐 아니라 Spring이 요청을 처리하다 낸 예외도 `GlobalExceptionHandler`가 바꾸고, 처리하지 못한 예외는 500 `INTERNAL_SERVER_ERROR`로 응답합니다(#637).
- `message`에는 오류 코드의 문구나 직접 쓴 검증 메시지만 넣습니다. 예외 원문(클래스 이름 · 입력값 · SQL)은 넣지 않고 서버 로그에만 남깁니다.
- 필수 파라미터 누락과 경로 · 쿼리 값의 타입 오류는 `INVALID_INPUT`의 기본 문구(`입력값을 확인해 주세요.`)를 씁니다. 파라미터 이름은 `message`에 넣지 않습니다(#638). 대부분의 파라미터는 사용자가 직접 의도해서 넣는 값이 아닙니다.

| 상태 | 언제 |
| --- | --- |
| 400 | 입력값 오류, 규칙 위반 (예: 가격이 100원 단위가 아님). 필수 파라미터 누락, 경로 · 쿼리 값의 타입 오류, 읽을 수 없는 본문(깨진 JSON · 없는 enum 값 · 빈 본문)도 `INVALID_INPUT` |
| 401 | 회원 API는 재발급(`/auth/refresh`)을 한 번 시도하고 실패하면 로그인 화면으로 이동. 별도 계정인 관리자 API의 401은 회원 재발급 없이 오류 표시 |
| 403 | 로그인했지만 권한 없음 (`FORBIDDEN`, 예: 다른 사람의 일정 수정). 상태를 바꾸는 요청의 CSRF 토큰이 없거나 틀리면 `INVALID_CSRF_TOKEN` → 프론트는 `XSRF-TOKEN` 쿠키를 다시 읽어 한 번 재시도 |
| 404 | 없거나, **존재 자체를 숨겨야 하는** 비공개 리소스. 없는 API 경로는 `NOT_FOUND`(로그인하지 않은 요청은 401이 먼저) |
| 405 | 경로는 있지만 그 HTTP 메서드를 받지 않음 (`METHOD_NOT_ALLOWED`) |
| 409 | 중복 (이미 팔로우함, 이미 구매함, 사용자명 중복) |
| 415 | 본문의 `Content-Type`을 받지 않음, 예: JSON API에 `text/plain` (`UNSUPPORTED_MEDIA_TYPE`) |
| 500 | 예상하지 못한 서버 오류 (`INTERNAL_SERVER_ERROR`). 원인은 서버 로그에만 남김 |

### 5.3 인증

| 항목 | 규칙 |
| --- | --- |
| 방식 | Access Token(JWT, 짧은 만료) + Refresh Token(임의 문자열, DB에는 SHA-256 해시만 저장) |
| 전달 | 둘 다 **httpOnly · Secure · SameSite=Lax 쿠키**. 프론트 JS는 토큰을 읽지 않습니다 |
| 로그인 상태 표시 | 토큰 쿠키를 쓰거나 지울 때 `pickong_session` 쿠키도 함께 쓰고 지웁니다. 값은 Access Token 만료 시각(epoch 초), 수명은 Refresh와 같고, 프론트가 읽도록 **HttpOnly가 아닙니다**(토큰 값은 없음). 만료된 Access 쿠키는 브라우저가 지워서 서버는 만료된 세션과 비로그인을 구분할 수 없으므로, 프론트가 이 값으로 만료를 알아내 요청 전에 미리 재발급합니다 (#332) |
| 재발급 | Refresh Token은 쓸 때마다 새로 발급(로테이션). 이미 교체된 토큰이 다시 오면 같은 family 전체를 폐기. 단 교체된 지 30초 안에 다시 오면(응답을 못 받은 재시도) 세션을 유지하고 새로 발급 |
| 세션 최대 수명 | Refresh Token은 7일이고 쓸 때마다 연장되지만, 첫 로그인부터 **30일**이 지나면 계속 접속해도 재발급이 401 `INVALID_REFRESH_TOKEN`(만료와 같음)이라 다시 로그인합니다. 토큰 · 쿠키 만료도 이 시각을 넘지 않습니다. 탈취된 토큰을 계속 재발급해 세션을 끝없이 늘리지 못하게 하려는 것입니다 (#553) |
| WebSocket | `/api/v1/ws` 핸드셰이크에 실린 같은 쿠키로 인증하고 Origin을 확인합니다(CONNECT 헤더에 토큰 없음). Access Token이 만료되면 서버가 연결을 닫고, 프론트는 `/auth/refresh` 후 다시 연결합니다 (5.9) |
| 관리자 | `admins` 테이블의 별도 계정. 회원 토큰으로는 `/api/v1/admin/**`에 접근할 수 없습니다. 역할은 최고 관리자 · 관리자 · 스태프 3단계입니다 (5.28) |
| 로그인 수단 | 카카오 · Google만. 회원(`users`)과 로그인 수단(`user_social_accounts`)을 분리하고 `(provider, provider_id)`는 UNIQUE. 이메일이 같다는 이유로 계정을 자동 연결하지 않습니다 |
| 최초 가입 | 처음 온 소셜 계정은 정식 토큰 대신 **임시 가입 세션 쿠키**만 받고 온보딩(`/signup`)으로 갑니다. 이 세션으로는 `/api/v1/auth/signup`, `/auth/username-availability`(그리고 공개 API인 관심사 목록 `/interests`)만 쓸 수 있고, 온보딩을 마쳐야 Access · Refresh Token이 발급됩니다 |
| 로그인 CSRF | OAuth2 `state`를 서버와 브라우저 쿠키에 함께 두고 콜백에서 비교합니다 |
| 계정 연결 | 로그인한 상태에서 `POST /me/social-accounts/{provider}`로 1회용 연결 주소를 받아 제공자 인증을 한 번 더 거칩니다. 다른 찜콩 계정에 연결된 소셜 계정은 거절하고, 가입할 때 사용한 로그인 수단(가장 먼저 연결된 것)은 해제할 수 없습니다 |
| 동시 재발급 | 프론트는 한 탭 안에서 재발급 요청을 하나로 묶습니다. 여러 탭이 동시에 재발급할 때의 유예 시간은 백엔드 구현 시 정합니다 |

쿠키 이름, 만료 시간, CSRF 대책(SameSite + Origin 검사 등)은 백엔드 구현 시 확정해서 이 표에 추가합니다. (mock 쿠키 이름: `pickong_at` · `pickong_rt` · `pickong_session` · `pickong_signup` · `pickong_oauth_state`)

### 5.4 식별자

| 리소스 | 경로·응답에 쓰는 값 |
| --- | --- |
| 게시물 · 장소 · 컬렉션 · 일정 | `public_id` (UUID). `{feedId}`, `{placeId}`, `{collectionId}`, `{planId}`는 모두 이 값 |
| 사용자 | `username` (`/users/{username}`) |
| 그 외 (댓글, 저장 장소, 일정 장소, 구매, 알림, 기기, 대화방, 추출 작업, 미디어, 정산, 신고, 제재, 약관) | DB `id`. 백엔드가 소유자·권한을 항상 확인 |

- JSON에서 모든 ID는 **문자열**로 보냅니다 (프론트 `Id = string`, 큰 숫자 정밀도 문제 방지).
- 공유 링크에 들어가는 리소스만 `public_id`를 씁니다. 순번 `id`가 밖에 노출되면 전체 개수나 다른 리소스 주소를 추측할 수 있기 때문입니다.

### 5.5 데이터 형식

| 종류 | 형식 | 예 |
| --- | --- | --- |
| 필드 이름 | camelCase | `likeCount`, `visitStatus` |
| 시각 | ISO-8601, 시간대 포함 (DB는 `TIMESTAMPTZ`) | `2026-11-20T14:30:00+09:00` |
| 날짜 / 시각만 | `YYYY-MM-DD` / `HH:mm` | `plan_date`, `fixed_time` |
| 금액 | 원 단위 정수 (KRW) | `price: 3000` |
| enum | DB 값 그대로 대문자 스네이크 문자열 | `PUBLIC`, `WANT_TO_GO` |
| 좌표 | `{ "lat": 37.54, "lng": 127.05 }` (WGS84) | |
| 지도 범위 | `bbox=서,남,동,북` (경도,위도,경도,위도) | `bbox=127.0,37.5,127.1,37.6` |

### 5.6 목록 · 페이지네이션 (제안)

- 무한 스크롤 목록(피드, 댓글, 메시지, 알림, 저장 장소)은 **커서 방식**: `?cursor=&size=` → `{ "items": [...], "nextCursor": "..." | null }`
- 메시지 목록만 끊김 복구용 `?after={메시지 id}&size=`도 받습니다. 그 id보다 새 메시지를 오래된 순으로 돌려주고, `cursor`와 함께 쓰지 않습니다. 이때 `nextCursor`는 **다음 요청의 `after` 값**(받은 것 중 가장 새 id)입니다 (5.9)
- 메시지 목록은 `?attachment=IMAGE|PLACE`(대소문자 무시)도 받습니다. 그 첨부가 붙은 메시지만 내역과 같은 기준(1:1 참여 시각, 차단 중 숨김 등)으로 돌려주고, 장소는 지금 보여 줄 수 있는 장소(지우지 않은 공개 장소)만입니다. 대화방 메뉴의 '공유한 이미지 · 장소'에 씁니다. `cursor`와 함께 쓰고 `after`와는 쓰지 않습니다(400 `INVALID_INPUT`, 그 밖의 값도 400)
- 관리자 화면처럼 페이지 번호가 필요한 목록만 `?page=&size=` → `{ "items", "page", "size", "totalCount" }`
- 예외: 관리자 사용자·게시물·신고 목록과 장소 제보 목록은 화면에 페이지가 없어 배열 전체를 돌려줍니다. 페이지 UI가 생기면 이 형식으로 바꿉니다.

### 5.7 공개 범위와 권한

- 공개 범위는 `PUBLIC`(전체) · `FOLLOWERS`(팔로워) · `PRIVATE`(나만) 세 가지이며, 게시물·컬렉션·장소·사용자 설정이 같은 값을 씁니다.
- **볼 수 있는지 판단은 백엔드가 합니다.** 프론트는 결과(데이터, 403, 404)를 표시만 합니다.
- 차단 관계, 유료 컬렉션 잠금(공개 적격 장소 미리보기 최대 2곳)도 백엔드가 응답에 반영해서 보냅니다 (`isLocked`, `lockedPlaceCount`, `saleStatus`). 가격·판매 상태 계약은 5.22입니다. 결제·구매와 구매자 스냅샷 계약은 5.22를 따릅니다.

---

### 5.8 사용자 제재·게시물 관리의 현재 API 계약 (2026-11-26)

이 절은 저장소의 실제 구현과 이번 작업의 구현 방향을 기록합니다. **팀 전체 정책 합의·외부 API 명세 공유는 아직 미완료**이며, 관리자 세션은 5.11을 따르고 컬렉션 연동은 별도 범위입니다. 아래 경로 앞에는 모두 `/api/v1`이 붙습니다.

| 기능 | Method · 경로 | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| 사용자 목록 | `GET /admin/users` | `q?`, `filter?=ALL\|REPORTED\|SANCTIONED` | 200 `AdminUser[]` |
| 회원 상세 | `GET /admin/users/{userId}/overview` | 내부 회원 ID | 200 `MemberOverview` 또는 404 `USER_NOT_FOUND` |
| 제재 등록 | `POST /admin/users/{userId}/sanctions` | `{type, reason}` | 201 `Sanction` |
| 특정 제재 해제 | `DELETE /admin/users/{userId}/sanctions/{sanctionId}` | 본문 생략 가능. 선택 본문 `{reason}` | 204, 본문 없음 |
| 게시물 목록 | `GET /admin/feeds` | `q?` | 200 `AdminContent[]` |
| 게시물 상세 (#578) | `GET /admin/feeds/{feedId}` | — | 200 `{id, author, visibility, hidden, reportCount, content, items[{type, url, placeId, caption, text}], places[], likeCount, commentCount, sponsored, sponsorName, createdAt, updatedAt}`. 공개 범위 · 숨김과 관계없이 보여 주고, 작성자 본인 기준으로 조립해 작성자만 볼 수 있는 장소도 나옴(사진 id · 좋아요 · 북마크 여부는 없음). 없거나 삭제됨 404 `FEED_NOT_FOUND`, 잘못된 id 400 `INVALID_INPUT` |
| 게시물 숨김·복구 | `PATCH /admin/feeds/{feedId}` | `{hidden, reason?}`. 숨김은 사유 필수 | 200 변경된 `AdminContent` |
| 신고 목록 | `GET /admin/reports` | `status=PENDING\|RESOLVED` | 200 기존 신고 배열. `target.images`(#362): 신고 증거 사진 `{url, order}` 배열(`url`은 서명 주소로 받은 시점부터 최소 30분 유효, `order`는 스냅샷 글의 `[사진 n]` 번호, 번호 순, 없으면 `[]`). `target.imageUrl`은 저장된 대표 이미지가 없으면 증거 사진 첫 장의 `url` |
| 신고 처리 | `POST /admin/reports/{reportId}/resolve` | 기존 `{action, memo, sanctionType?}` | 200 처리된 기존 신고 표현 |

- `AdminUser`는 `{id, username, nickname, profileImageUrl, isCreator, reportCount, postCount, status, sanction, sanctions}`입니다. `isCreator`는 기반 조회 구현 전까지 null(확인 불가)이며 신고 수·게시물 수는 실제 조회값입니다. 탈퇴 상태를 숨기거나 ACTIVE로 바꾸지 않습니다.
- `MemberOverview`는 `user`, `joinedAt`, `followerCount`, `followingCount`, `commentCount`와 `posts`, `comments`, `reports`, `sanctionHistory`를 반환합니다. 활동 목록은 생성 시각과 내부 ID 기준 내림차순으로 각 20건입니다. 관리자가 숨긴 글은 `hidden`으로 표시하며 삭제 게시물과 삭제·내용이 빈 댓글은 제외합니다. 제재 이력은 종료·해제 건을 포함하며 신고자 식별자·연락처·인증정보는 응답 필드에 두지 않습니다.
- `Sanction`은 `{id, type, reason, startedAt, until}`입니다. `type`은 `WARNING · SUSPEND_7 · SUSPEND_30 · BAN`, 기간 정지 외 `until`은 null입니다. `sanctions`는 현재 유효한 모든 제재, `sanction`은 이용 제한 우선·없으면 최신 경고입니다. REPORTED는 처리 상태와 무관한 신고 이력, SANCTIONED는 경고를 포함한 유효한 제재 기준입니다.
- `AdminContent`는 `{id, type:"POST", title, author, imageUrl, visibility, price, hidden, reportCount, createdAt, link}`입니다. `author`는 `AdminUserSummary` 또는 null입니다. 현재 `imageUrl`, `price`, `link`는 null이며 미구현 상세 경로를 만들지 않습니다. 삭제 게시물은 제외하고 숨김·모든 공개 범위를 포함하며, 생성 시각·동률 시 내부 ID 내림차순입니다. 검색은 제목 첫 줄·작성자 닉네임 기준입니다.
- 내부 사용자·제재·신고 ID는 JSON 문자열이고 경로에서는 양의 BIGINT입니다. **게시물 ID는 회원용 · 관리자 모두 `feeds.public_id`의 UUID 문자열입니다(#200).** 게시물 경로(`/feeds/{id}` 및 하위 좋아요 · 북마크 · 댓글), 게시물 응답 `id`, 피드 지도 `postIds`, 댓글 응답 `postId`, DM 게시물 첨부 `postId` · 카드 `id`, 신고 `targetId`(게시물)가 모두 이 값입니다. 형식이 틀리거나 없는 게시물은 404 `FEED_NOT_FOUND`(DM은 `POST_NOT_FOUND`, 신고는 `REPORT_TARGET_NOT_FOUND`)입니다. 게시물 목록(추천 · 팔로잉 · 프로필)의 `nextCursor`는 알아보기 어려운 문자열(작성 시각 + 공개 id)이라 다음 요청의 `cursor`로 그대로 보내고, 형식이 틀리면 400 `INVALID_CURSOR`입니다. 댓글 ID는 숫자 문자열로 둡니다. 댓글 경로는 항상 게시물 공개 id 아래(`/feeds/{id}/comments/{commentId}`)이고 소속 · 열람 권한을 확인해서, 번호를 바꿔 넣어도 다른 댓글을 볼 수 없기 때문입니다(#303에서 결정).
- 제재·숨김 사유는 공백 불가, 해제·복구 사유는 선택입니다. 모두 최대 200 Unicode 코드 포인트이며 원래 제재 사유는 해제 시 변경하지 않습니다. 추가 기간 정지·이미 끝난 제재 재해제·이미 처리한 신고 재처리는 409입니다. 삭제된 콘텐츠의 숨김·복구는 404입니다. 이미 같은 숨김 상태이면 멱등 처리하고 실제 상태 변경만 로그에 남깁니다.
- 주요 오류는 기존 `{status, code, message}`를 유지합니다. `ACTIVE_SANCTION_EXISTS`, `SANCTION_ALREADY_ENDED`, `SANCTION_ALREADY_EXPIRED`, `DUPLICATE_SANCTION_SOURCE`, `ALREADY_RESOLVED`는 409, `SANCTION_NOT_FOUND`, `FEED_NOT_FOUND`, `REPORT_NOT_FOUND`는 404입니다. 상세 코드는 각 모듈의 `ErrorCode`를 기준으로 합니다.
- `/admin/**`는 ACTIVE 관리자와 `ROLE_ADMIN`이 필요합니다. 영구 정지(`BAN`)와 제재 해제는 `SUPER_ADMIN` · `OPERATOR`만 하고, `STAFF`는 403 `FORBIDDEN`입니다(신고 처리의 `sanctionType: BAN`도 같음, 5.28). 인증 없는 조회는 401, 일반 회원은 403입니다. 쓰기는 기존 CSRF가 먼저 검사되므로 CSRF가 없거나 틀리면 403 `INVALID_CSRF_TOKEN`입니다. 관리자 ID·원인 신고 ID는 클라이언트가 지정하지 않습니다.
- 직접 제재·숨김은 신고를 자동 종료하지 않습니다. 신고 처리에서는 선택한 신고만 종료하며 스냅샷을 보존합니다. 게시물·댓글 숨김과 사용자 제재를 지원하고, 컬렉션의 제재·숨김은 501 `REPORT_ACTION_NOT_SUPPORTED`로 대기 상태를 유지합니다. 컬렉션 기각은 가능합니다.
- 계정 상태는 `ACTIVE · SUSPENDED · BANNED · WITHDRAWN_PENDING · WITHDRAWN`입니다. WARNING은 정상 이용, SUSPENDED/BANNED는 로그인·재발급·회원 기능 불가이고 공개 콘텐츠는 비회원으로 조회할 수 있습니다. 인증 시 만료 정지를 확인하며 다른 유효한 이용 제한이 없을 때만 ACTIVE로 복구합니다. 제재 시 Refresh Token 전체 폐기는 커밋 후 처리하며 Access Token도 요청 시 계정 상태로 제한합니다. 탈퇴 중인 계정의 옛 Access Token을 사용한 재탈퇴 요청은 401이고, 복구 쿠키를 통한 탈퇴 취소는 유지합니다.

**관리자 콘텐츠 통계와 감사 CSV**

| 기능 | Method · 경로 | 요청 | 성공 응답 |
| --- | --- | --- | --- |
| 관리자 처리 건수 | `GET /admin/stats` | 관리자 이상 | 기존 응답에 `pendingRefunds`(요청·처리 중·결과 확인 중), `scheduledSettlements`(PENDING·CONFIRMED), `sanctionedUsers`(유효 제재 회원, 경고 포함), `hiddenContents`(삭제되지 않은 관리자 숨김 게시물·댓글) 추가 |
| 콘텐츠 통계 | `GET /admin/stats/contents` | `days=0·7·30·90`, `limit=10·100` | 200 `{feeds, places, regions, authors, applied:{days, limit}}`. 빠지면 0 · 10. 허용값 밖이거나 정수 형식이 아니면 400 `INVALID_INPUT` |
| 감사 CSV 내보내기 요청 | `POST /admin/audit-logs/export` | 선택 필터 `action`, `adminUsername`, `from`, `to`와 `rowCount`, `truncated` | 204 |

- 콘텐츠 통계 기본값은 전체 기간(`0`)과 상위 `10`건입니다. 기간을 지정하면 서울 기준 오늘을 포함한 첫날 자정부터 반응·장소 저장·게시물 생성 시각을 집계합니다. 잘못된 값은 400 `INVALID_INPUT`입니다.
- 감사 CSV 기록은 활성 `SUPER_ADMIN`과 CSRF가 필요합니다. 인증된 관리자 ID, 서버 시각, 필터 요약과 클라이언트가 보고한 행 수·잘림 여부를 기존 `ADMIN_AUDIT_LOG_CSV_EXPORT` 감사 행으로 저장합니다. 일치하는 관리자 필터는 내부 ID로 기록합니다. 감사 행의 의미는 내보내기 요청이며 브라우저 파일 저장 성공은 별도로 확인할 수 없습니다.

**관리자 유료 API 사용량**

| 기능 | 요청 | 권한과 응답 |
| --- | --- | --- |
| 사용량 조회 | `GET /api/v1/admin/api-usage` | `SUPER_ADMIN` · `OPERATOR`(#502, 스태프 403), 200 `{generatedAt, alertConfigured, apis}` |
| 한도 변경 | `PUT /api/v1/admin/api-usage/{id}/limit` | SUPER_ADMIN과 CSRF, `{monthlyLimit, blockOnLimit}` → 200 해당 API의 사용량 |

API ID는 `gemini`와 `kakao-walk`입니다. `monthlyLimit`은 null 또는 1~10,000,000 정수이고, null이면 차단을 켤 수 없습니다. 기본값은 한도 없음과 차단 OFF입니다. 잘못된 입력은 400 `INVALID_INPUT`, 미등록 ID는 404 `API_USAGE_NOT_FOUND`입니다.

`today`, `month`, `failedMonth`는 서울 기준 호출 횟수입니다. `daily`는 오늘 포함 7일간의 호출 수를 반환하며, `alerts`는 이번 달 성공적으로 전송한 임계값과 시각을 반환합니다. 차단된 요청은 집계에서 제외되며, 차단 OFF 상태에서는 한도를 넘은 호출도 집계합니다. 한도 변경에는 인증된 관리자 ID와 변경 전후 값이 감사 로그에 저장됩니다.

### 5.9 WebSocket (STOMP) 계약

DM · 그룹 채팅의 실시간 전달 형식입니다. 서버 구조와 결정 이유는 [backend_blueprint.md](backend_blueprint.md) 5.4에 있습니다.

**연결**

| 항목 | 규칙 |
| --- | --- |
| 주소 | `/api/v1/ws` (STOMP over WebSocket, SockJS 없음). Next rewrites를 거치지 않습니다(5.1) |
| 인증 | 핸드셰이크에 실린 Access Token 쿠키. CONNECT 헤더에 토큰을 넣지 않습니다. 실패하면 핸드셰이크가 401로 거절됩니다 |
| heartbeat | `10000,10000` (서버 · 클라이언트 모두 10초) |
| 재연결 | 끊기면 점점 늘어나는 간격으로 다시 연결합니다 (제안: 1초부터 두 배씩, 최대 30초). 연결된 뒤 ERROR `TOKEN_EXPIRED`를 받으면 `/auth/refresh`를 먼저 보내고 다시 연결합니다 |
| 연결 실패 확인 | **브라우저 WebSocket은 핸드셰이크 실패의 HTTP 상태(401 · 403)를 알려 주지 않습니다**(close code 1006). 그래서 CONNECTED 전에 실패하면 `GET /conversations/unread-count`를 HTTP 클라이언트로 한 번 보냅니다. 이 API는 핸드셰이크와 같은 보안 필터를 거치므로 상태가 그대로 드러납니다(`GET /me`는 약관 재동의 중에도 허용되어 쓰지 않음). 401이면 기존 재발급 흐름(실패하면 로그인 화면), **403(`TERMS_RECONSENT_REQUIRED` 등)이면 재연결하지 않고 기존 HTTP 오류 처리(재동의 화면)로 넘깁니다.** 성공하면 네트워크 문제로 보고 백오프로 재연결합니다 |
| 다시 맞추기 | (재)연결 직후와 탭이 다시 보일 때 대화 목록 · 안 읽은 수 · 열린 대화방의 `GET /conversations/{id}/messages?after={마지막 메시지 id}`를 다시 불러옵니다. 응답의 `nextCursor`가 null이 될 때까지 그 값을 다시 `after`로 보냅니다. 끊긴 동안의 이벤트는 다시 오지 않습니다 |

**보내기 (SEND)**

| 목적지 | 본문 | 결과 |
| --- | --- | --- |
| `/app/dm.send` | `{ "conversationId": "42", "clientMessageId": "UUID", "text": "안녕", "attachment": null }` 또는 사진과 함께 `"attachment": { "type": "IMAGE", "mediaId": "123" }`, 장소와 함께 `"attachment": { "type": "PLACE", "placeId": "장소 공개 id(UUID)" }`, 게시물과 함께 `"attachment": { "type": "POST", "postId": "77" }` | 성공하면 참여자 전원(보낸 사람 포함)에게 `MESSAGE_CREATED` |
| `/app/dm.read` | `{ "conversationId": "42", "lastReadMessageId": "1001" }` | 다른 참여자와 내 다른 탭에 `READ_UPDATED`. 읽음 위치는 뒤로 가지 않습니다 |

- 본문은 2,000자(코드 포인트, 이모지 한 개 = 1자)까지이고 받은 그대로 저장합니다(앞뒤 공백 유지). 넘으면 400 `MESSAGE_TOO_LONG`입니다. **첨부가 없으면** 본문이 비었거나 공백뿐일 때 400 `EMPTY_MESSAGE`이고, **첨부가 있으면 본문은 선택**입니다(`text`가 null · 빈 값 · 공백뿐이면 본문 없이 저장).
- **첨부는 메시지당 1개, 사진(`IMAGE`, #230) · 장소(`PLACE`, #236) · 게시물(`POST`, #241)을 받습니다.** 모르는 종류는 400 `ATTACHMENT_NOT_SUPPORTED`, 첨부 종류가 없거나 id 형식이 틀리면 400 `INVALID_INPUT`입니다.
  - 사진은 먼저 `POST /media/presigned`에 `purpose: "MESSAGE"`로 올리고 확인(`confirm`)까지 마친 뒤 그 `mediaId`를 보냅니다(5.10). 채팅 사진은 공개 주소가 없는 저장소에 들어갑니다.
  - 오류: 없거나 남의 사진 404 `MEDIA_NOT_FOUND`, 확인 전 400 `MEDIA_NOT_UPLOADED`, 실패한 사진 409 `MEDIA_UPLOAD_FAILED`, 채팅용이 아닌 사진(피드용 등) 400 `MEDIA_PURPOSE_MISMATCH`, 다른 메시지에 이미 보낸 사진 409 `MESSAGE_IMAGE_IN_USE`. 같은 `clientMessageId`로 다시 보내면 이 확인 없이 기존 메시지를 다시 확인해 줍니다.
  - 장소는 장소의 공개 id(`places.public_id`)를 보냅니다. 지워지지 않은 **공개 장소만** 보낼 수 있고, 없거나 지웠거나 공개가 아니면(내 비공개 장소도) 404 `PLACE_NOT_FOUND`입니다. 메시지에는 장소 id만 저장하고 카드는 볼 때마다 지금 장소 정보로 보여 줍니다(아래 받기).
  - 게시물은 게시물 id(게시물 API의 `id`, 문자열 정수)를 보냅니다. **보내는 사람이 볼 수 있는 게시물만** 보낼 수 있고(게시물 상세와 같은 기준), 아니면 404 `POST_NOT_FOUND`입니다. 받는 사람은 자기 권한으로 봅니다(5.13).
- `clientMessageId`는 프론트가 메시지마다 만드는 UUID입니다. **다시 보낼 때는 같은 값을 씁니다.** 서버는 같은 값이면 새로 저장하지 않고 기존 메시지로 다시 확인해 줍니다.
- 메시지 보내기용 HTTP API는 없습니다. 읽음은 HTTP `PATCH /conversations/{id}/read`로도 할 수 있습니다.

**받기 (SUBSCRIBE)**

연결하면 아래 두 곳을 한 번씩 구독합니다. 대화방마다 따로 구독하지 않습니다.

| 목적지 | 내용 |
| --- | --- |
| `/user/queue/dm` | `{ "type": "…", "data": { … } }` 형식의 대화 이벤트 |
| `/user/queue/errors` | 보내기 오류 `{ "status": 403, "code": "…", "message": "사용자에게 보여 줄 문장", "clientMessageId": "UUID" \| null }` |
| `/user/queue/notifications` | 새 알림 소식 `{ "type": "NOTIFICATION_CREATED" }` (5.16) |

| `type` | `data` | 언제 |
| --- | --- | --- |
| `MESSAGE_CREATED` | 메시지 목록 API의 메시지 항목과 같은 형식(`type` · `sender` · `system` 포함) + `conversationId`, `clientMessageId` | 새 메시지 (보낸 사람에게는 전송 확인). 그룹 안내 메시지(`type: "SYSTEM"`)도 이 이벤트로 옵니다 |
| `READ_UPDATED` | `{ "conversationId", "userId", "lastReadMessageId" }` (`userId`는 회원 공개 id) | 누군가 읽음 위치를 옮김. 프론트는 대화방의 `readPositions`를 옮겨 메시지별 안 읽은 사람 수를 줄입니다 |
| `CONVERSATION_UPDATED` | `{ "conversationId" }` | 대화방 정보가 바뀌었는데 메시지를 받지 않는 회원에게(예: 그룹을 나간 사람의 다른 탭). 프론트는 목록 · 상세를 다시 불러옵니다 |

- 그룹의 만들기 · 초대 · 나가기 · 이름 변경 · 사진 변경(5.15)은 안내 메시지(`MESSAGE_CREATED`, 메시지 `type: "SYSTEM"`, `system: { event, actor, targets, title }`)로 오므로 받은 쪽은 목록 · 상세를 다시 불러오면 됩니다. 안내 메시지는 안 읽은 수에 세지 않습니다.
- 입력 중 표시 같은 이벤트는 만들 때 `type`을 추가합니다. **프론트는 모르는 `type`을 무시합니다.**
- 메시지 순서는 `id` 순서입니다. 이벤트와 다시 불러온 목록이 겹칠 수 있으므로 `id`로 중복을 없앱니다.
- 보낸 사람은 `senderId`(회원 공개 id `users.public_id`)로 나타냅니다. 회원 내부 id는 보내지 않습니다.

**오류**

| 종류 | 전달 | 연결 |
| --- | --- | --- |
| 업무 오류: 없거나 참여하지 않은 대화방 404 `CONVERSATION_NOT_FOUND`, 400 `EMPTY_MESSAGE` · `MESSAGE_TOO_LONG` · `ATTACHMENT_NOT_SUPPORTED`, 사진 첨부 오류(5.9 첨부 · 5.10), 장소 첨부 404 `PLACE_NOT_FOUND`, 게시물 첨부 404 `POST_NOT_FOUND`, 1:1 차단(5.14) 409 `CANNOT_CHAT_BLOCKED`, 입력 형식 400 `INVALID_INPUT`(ID 형식, 다른 대화방에서 이미 쓴 `clientMessageId`), 읽음 위치 404 `MESSAGE_NOT_FOUND` | `/user/queue/errors`. `status` · `code` · `message`는 HTTP 오류 응답(5.2)과 같은 값 | 유지 |
| 토큰 만료 | STOMP ERROR 프레임 (`message` 헤더 `TOKEN_EXPIRED`). 받기만 하는 연결은 프레임 없이 WebSocket close(1008, 이유 `TOKEN_EXPIRED`) | 서버가 닫음 → 재발급 후 재연결 |
| 허용되지 않은 목적지 구독 · 보내기, 로그인 없이 CONNECT, 연결 중 이용할 수 없게 된 계정 | STOMP ERROR 프레임 (`FORBIDDEN_DESTINATION` · `UNAUTHORIZED` · `ACCOUNT_UNAVAILABLE`) | 서버가 닫음 |
| 전송 확인이 오지 않음 | (서버 응답 없음) | 프론트가 10초 뒤 실패로 표시하고, 재전송은 같은 `clientMessageId`로 (제안) |

### 5.10 채팅 사진 (비공개 사진 · 서명된 주소, #230)

채팅 사진은 대화방 참여자만 봐야 해서 **공개 주소가 없는 저장소**에 두고, 볼 때마다 몇 분짜리 서명된 주소(Presigned GET)로 엽니다. 게시물 사진도 비공개 저장소이고(#231), 게시물 응답의 `photos[].url`은 1시간 서명 주소(30분 단위로 같은 주소)입니다. 공개 저장소에는 관리자 장소 사진만 둡니다.

**올리기:** 피드와 같은 흐름에 용도만 더합니다.

| 단계 | 요청 | 응답 |
| --- | --- | --- |
| 발급 | `POST /media/presigned { contentType, sizeBytes, purpose: "MESSAGE" }` (`purpose`는 `FEED` · `MESSAGE` · `GROUP_IMAGE`(그룹 대표 사진, 5.15) · `SAVED_PLACE` · `PROFILE_IMAGE`(프로필 사진, 5.23), 없으면 `FEED`) | 201 `{ mediaId, uploadUrl, uploadHeaders }`. 비공개 저장소 설정이 없으면 503 `MEDIA_STORAGE_UNAVAILABLE`. 회원당 최근 10분 30번 · 24시간 200번(용도 합산)을 넘으면 429 `UPLOAD_LIMIT_EXCEEDED`(#354, 발급 이력 `media_upload_issues`로 세어 사진을 지워도 줄지 않음) |
| 저장소에 PUT | `uploadUrl`에 `uploadHeaders` 그대로 | (저장소 응답) |
| 확인 | `POST /media/{mediaId}/confirm` | 200 `{ mediaId, url, contentType, sizeBytes }`. **`FEED` · `MESSAGE`는 `url`이 null**(공개 주소 없음) |
| 보내기 | STOMP `/app/dm.send`의 `attachment: { type: "IMAGE", mediaId }` (5.9) | `MESSAGE_CREATED` |
| 삭제 (게시물 사진만, #172) | `DELETE /media/{mediaId}` | 204. 남의 사진 · 없는 사진 404 `MEDIA_NOT_FOUND`, 게시물 사진이 아님 400 `MEDIA_PURPOSE_MISMATCH`, 게시물에 붙어 있음 409 `MEDIA_IN_USE`. 처리 대기 신고의 증거 사진은 신고 여부가 드러나지 않게 204로 답하고 지우지 않으며, 이후 그 사진의 삭제 · 연결 요청은 404 `MEDIA_NOT_FOUND`(#362, 신고 처리 뒤 정리 스케줄러가 지움) |

- 사진 한 장은 메시지 하나에만 보낼 수 있습니다. 다시 보내려면 새로 올립니다.

**받기:** 메시지(`MessageDto`, 내역 · 마지막 메시지 · `MESSAGE_CREATED` 모두)의 `attachment`는 아래 형식입니다.

```json
{ "type": "IMAGE", "url": "/api/v1/conversations/42/messages/1001/image" }
```

- `url`은 **바뀌지 않는 우리 API 주소**입니다. 저장소 주소를 직접 주지 않습니다.
- `GET /conversations/{conversationId}/messages/{messageId}/image`: 로그인한 참여자가 그 메시지를 볼 수 있으면(대화 내역과 같은 기준) **302**로 서명된 저장소 주소(유효 10분)로 보냅니다. 응답에 `Cache-Control: private, max-age=540`을 붙여 같은 브라우저는 9분 동안 다시 묻지 않습니다. 볼 수 없으면 404 `CONVERSATION_NOT_FOUND` · `MESSAGE_NOT_FOUND`(있다는 것을 알리지 않음), 사진이 없는 메시지도 404 `MESSAGE_NOT_FOUND`입니다.
- 브라우저는 `<img src>`로 이 주소를 그대로 엽니다. 같은 출처(`/api/*` rewrites, 5.1)라 쿠키가 실리고, 302 뒤의 저장소 주소는 이미지 요청이라 CORS가 필요 없습니다. **Next 이미지 최적화(`/_next/image`)를 거치면 안 됩니다**(서버가 쿠키 없이 가져와 401).
- 대화방을 나간 사람은 새 서명 주소를 받을 수 없고, 이미 받은 서명 주소는 10분 안에 만료됩니다.

### 5.11 관리자 지도 장소와 사진

`/admin`으로 시작하는 아래 API 경로에는 `/api/v1`이 붙습니다. JSON 성공 응답은 래퍼 없이 반환합니다. JSON 조회는 활성 관리자 세션이 필요합니다. 장소 쓰기와 미디어 발급·확인은 `SUPER_ADMIN` 또는 `OPERATOR`의 세션과 CSRF 토큰이 필요합니다. `STAFF`는 장소 조회만 가능합니다 (5.28).

| Method · 경로 | 요청 | 성공 |
| --- | --- | --- |
| `GET /admin/places` | 본문·페이지 파라미터 없음 | 200 `PlaceSummary[]`, 비어 있으면 `[]` |
| `GET /admin/places/{placeId}` | 공개 UUID | 200 `PlaceDetail` |
| `POST /admin/places` | `{name,address,category,lat,lng,businessHours?,hoursExceptions?,mediaId?}` | 201 `PlaceDetail` |
| `PATCH /admin/places/{placeId}` | 수정할 필드만 | 200 `PlaceDetail` |
| `DELETE /admin/places/{placeId}` | 본문 없음 | 204 |
| `POST /admin/media/presigned` | `{contentType,sizeBytes}`. MIME 문자열과 Java `Long` 범위의 JSON 정수만 받고 추가 필드는 거부 | 201 `{mediaId,uploadUrl,uploadHeaders}` |
| `PUT {uploadUrl}` | 원본 이미지 바이트와 발급 헤더 | 200, 본문 없음 |
| `POST /admin/media/{mediaId}/confirm` | 본문 없음 | 200 `{mediaId,url,contentType,sizeBytes}` |

`PlaceSummary`는 `{id,name,address,category,sourceType,imageUrl}`입니다. ID는 UUID 문자열, 주소·카테고리·대표 사진 URL은 기존 데이터에서 null일 수 있습니다. 상세는 `visibility`, `lat`, `lng`, `businessHours`, `hoursExceptions`를 추가합니다. 빈 영업시간 배열은 `[]`입니다. 출처는 저장값 그대로 반환하며 알려지지 않은 출처도 조회합니다.

등록은 이름·주소·허용 카테고리·위도·경도를 요구하고 서버가 SYSTEM·PUBLIC을 정합니다. 수정은 활성 PUBLIC SYSTEM만 가능하며 생략한 값은 유지됩니다. 시간 배열의 `[]`는 전체 제거, `null`은 400입니다. 삭제는 장소와 관련 행을 보존하고 활성 조회에서 제외합니다.

정기 영업시간 원소는 `{dayOfWeek,openTime,closeTime,closed}`이며 일요일은 0입니다. 시간은 자정부터의 분이며 시작은 0~1439, 종료는 시작보다 크고 길이는 최대 1440분입니다. 정기 휴무는 `0,0,true`입니다. 날짜 예외는 `{exceptionDate,closed,openTime,closeTime,note}`이며 ISO 날짜를 사용합니다. 예외 휴무의 두 시간은 null입니다. 요일별·날짜별 각 한 행을 허용합니다.

**미디어 발급·업로드·확인**

`mediaId`는 `1`~`9223372036854775807` 범위의 양의 Java `Long`을 나타내는 십진 문자열입니다. 선행 0·부호·공백이 있는 문자열과 JSON 숫자는 거부합니다. JavaScript에서는 `Number`로 변환하지 않습니다. Mock은 `bigint` 카운터로 ID를 순서대로 할당해 문자열로 반환합니다. 장소의 공개 UUID 및 Mock 이미지 GET에 쓰이는 UUID는 각각 별도 식별자입니다.

발급은 JPEG·PNG·WebP의 MIME을 정규화하며 크기는 1바이트~10 MiB입니다. Spring은 기본 5분의 저장소(Supabase Storage S3 API) 서명 URL을, Mock은 5분의 동일 출처 토큰 URL을 발급합니다. PUT은 관리자 세션 쿠키를 생략하고 발급 응답의 `Content-Type`과 `If-None-Match: *`로 발급 때 알린 바이트를 보냅니다. 프론트는 원본을 압축(긴 변 1440px, WebP 또는 JPEG, 1MB 목표)한 뒤 그 형식·크기로 발급받습니다(저장소 버킷 최대 1MB). Spring 서명에는 `Content-Length`도 포함하며 브라우저가 전송 길이를 처리합니다. 조건부 저장으로 이미 저장된 객체의 덮어쓰기를 막고 중복 PUT에 412를 반환합니다(AWS S3 · Mock). Supabase Storage는 이 조건을 무시해 서명 유효 시간 안의 같은 크기 · 종류 PUT을 덮어씁니다. 버킷 최대 크기를 넘는 PUT은 413입니다. PUT 유효기간 안에 저장된 파일은 기간이 지난 뒤에도 확인할 수 있습니다.

발급 상태는 `PENDING`입니다. 확인 시 객체가 없으면 `PENDING`을 유지합니다. 저장된 객체가 크기·MIME·컨테이너 검사에 통과하면 `UPLOADED`로 확정하고, 일치하지 않으면 `FAILED`로 전환합니다. 성공한 확인을 반복하면 같은 미디어 정보를 반환합니다. Spring은 저장소 객체 메타데이터와 필요한 범위의 바이트를 읽고, Mock은 저장된 버퍼를 검사합니다. 검증 범위는 파일의 메타데이터와 필요한 컨테이너 구조까지입니다.

**장소 사진 연결**

| 요청 | `mediaId` 생략 | `mediaId: null` | 유효한 문자열 `mediaId` |
| --- | --- | --- | --- |
| `POST /admin/places` | 사진 없이 등록 | 400 `INVALID_INPUT` | 확정된 사진 연결 |
| `PATCH /admin/places/{placeId}` | 기존 사진 유지 | 연결 제거 | 다른 ID는 교체, 같은 ID는 검증 후 유지 |

미디어 소유권은 발급 관리자 계정에 남으므로 같은 계정에서 재로그인한 뒤에도 유지됩니다. 본인 소유의 확정 미디어만 명시적으로 연결할 수 있으며, 미존재와 타 계정 ID는 같은 404를 반환합니다. 다른 장소에 이미 연결된 미디어는 재사용할 수 없고, 소프트 삭제된 장소도 사진 점유를 유지합니다. 사진을 제거하거나 교체해 연결이 해제되면 소유자가 이전 미디어를 다시 사용할 수 있습니다. 상세 GET은 사진 조회 주소 `imageUrl`을 반환하며 사진이 없으면 null입니다.

Spring은 장소 쓰기 본문에서 `imageUrl`을 거부합니다. Mock은 구형 호출과의 호환을 위해 `POST /admin/places/mock-media`와 장소 POST·PATCH의 제한된 `imageUrl` 쓰기를 지원합니다. 구형 직접 업로드는 동일한 관리자 쓰기 권한과 CSRF를 적용하고 201 `{imageUrl}`을 반환합니다. 직접 연결에는 허용된 로컬 정적 이미지 경로 또는 본인이 구형 API로 올린 정확한 URL만 사용할 수 있습니다. 외부 URL, 다른 계정의 이미지, 신규 미디어의 조회 URL, 경로·인코딩 변형은 거부합니다. 기존 `GET /admin/places/mock-media/{imageId}`와 fixture 이미지 조회는 유지하며, 프론트 장소 쓰기는 `mediaId`를 사용합니다.

**오류 응답**

| HTTP | 코드 | 조건 |
| --- | --- | --- |
| 400 | `INVALID_INPUT` | 요청 JSON, 필드·타입, 미디어 ID 또는 장소 UUID가 잘못됨 |
| 400 | `MEDIA_TYPE_NOT_ALLOWED` | 발급할 MIME을 지원하지 않음 |
| 400 | `MEDIA_TOO_LARGE` | 발급 크기가 1바이트~10 MiB 범위를 벗어남 |
| 404 | `MEDIA_NOT_FOUND` | 미디어가 없거나 타 관리자 소유 |
| 400 | `MEDIA_NOT_UPLOADED` | 객체 없이 확인을 요청하거나 확인 전 미디어를 연결함 |
| 400 | `MEDIA_FILE_MISMATCH` | 확인 시 저장된 객체가 발급 조건 또는 이미지 구조와 불일치. Mock PUT의 크기 불일치에서도 반환 |
| 400 | `MEDIA_IMAGE_TOO_LARGE` | 게시물 사진 확인 시 긴 변이 4096px를 넘음 (#182, 픽셀 폭탄 방지). FAILED로 바뀌고 파일은 지워짐. 프론트는 긴 변을 1440px로 줄여 올려 정상 사용에서는 나오지 않음 |
| 409 | `MEDIA_UPLOAD_FAILED` | `FAILED` 상태의 미디어를 다시 확인하거나 연결함 |
| 409 | `PLACE_IMAGE_ALREADY_LINKED` | 이미 다른 장소가 사진을 점유함 |
| 404 · 409 | `PLACE_NOT_FOUND` · `PLACE_NOT_MANAGEABLE` | 각각 조회 범위 밖의 장소, 관리할 수 없는 비-SYSTEM 장소 |
| 503 | `MEDIA_STORAGE_UNAVAILABLE` | Spring의 저장소 장애 또는 Mock의 ID 할당 한도 초과 |

Spring과 Mock의 미디어 JSON API 오류 본문은 `{status,code,message}`입니다. PUT 오류는 목적지별로 다릅니다. Mock PUT은 토큰·만료·헤더 조건 위반에 403, 중복 저장에 412를 반환하며 두 경우 모두 `MEDIA_PUT_FAILED`를 사용합니다. 실제 저장소 PUT 오류는 저장소가 반환합니다.

프론트가 응답을 거부할 때는 `MEDIA_INVALID_RESPONSE`(내부 `ApiError.status` 502)를 생성합니다. 외부 업로드 주소의 형식은 유효하지만 저장소 주소 설정(`NEXT_PUBLIC_ADMIN_MEDIA_UPLOAD_ENDPOINT`)이 없거나 형식이 틀리면 프론트에서 `MEDIA_UPLOAD_ORIGIN_UNCONFIGURED`(내부 503)를 생성합니다.

**관리자 세션**

| Method · 경로 | 요청 | 성공 |
| --- | --- | --- |
| `GET /admin/auth/csrf` | 본문 없음 | 204, XSRF-TOKEN 쿠키 준비 |
| `POST /admin/auth/login` | `{username,password}`, CSRF 필요 | 200 `{role,sessionKey}`, 관리자 세션 쿠키 |
| `GET /admin/auth/me` | 유효한 관리자 세션 | 200 `{role,sessionKey}` |
| `POST /admin/auth/logout` | 유효한 관리자 세션과 CSRF | 204, 서버 세션 무효화 |

관리자 세션은 경로가 `/api/v1/admin`인 HttpOnly 쿠키를 사용합니다. `sessionKey`는 클라이언트 캐시 구분값입니다. 익명 조회와 잘못된 로그인은 401이며, 조회 전용 관리자의 쓰기는 403 `FORBIDDEN`입니다. Spring은 회원의 관리자 조회에 403, CSRF 불일치에 403 `INVALID_CSRF_TOKEN`을 반환하며 로그인 시도 제한은 429입니다. Mock은 관리자 세션이 없는 회원 조회에 401 `UNAUTHORIZED`, 세션이 있는 관리자의 CSRF 불일치에 403 `FORBIDDEN`을 반환합니다.

**회원 공개 상세**

회원 `GET /places?bbox=서,남,동,북&category=&cluster=&system=&excludeSaved=&zoom=`는 범위 내 활성 PUBLIC 장소와 클러스터를 반환합니다. `GET /places/{placeId}`는 Mock과 Spring에서 공통 중첩 계약을 반환합니다.

`bbox` 말고는 모두 선택입니다. `excludeSaved`와 `zoom`을 보내지 않으면 두 파라미터가 생기기 전과 응답이 같습니다.

| 파라미터 | 뜻 |
| --- | --- |
| `excludeSaved=true` | 로그인한 회원이 저장한 장소를 묶음 개수와 목록에서 뺍니다. 저장 핀을 따로 그리는 화면에서 같은 장소를 두 번 세지 않게 합니다. 묶음의 목록(`cluster=false`)을 열 때도 같은 값을 보내야 개수와 목록이 맞습니다 |
| `zoom=11~21` | 화면의 지도 줌(512px 타일 기준 정수. 네이버 GL 줌은 반올림, 래스터 줌은 1을 뺀 값). 묶는 칸 크기를 줌으로 정하고, `bbox`에 걸친 칸은 `bbox` 밖 부분까지 셉니다. 그래서 `bbox` 바로 바깥의 장소 · 묶음이 응답에 들어올 수 있습니다. 정수가 아니거나 범위를 벗어나면 400 `INVALID_INPUT`. `cluster=false`에는 쓰이지 않습니다 |

| 필드 | 응답 |
| --- | --- |
| `place` | 공개 ID, 이름, 주소, 카테고리, 평평한 `lat`·`lng`, 사진 URL, 공개 범위, `isCustom`, `description`(없으면 `null`) |
| `saved` | 요청 회원 본인의 기존 `SavedPlaceDto` 또는 `null` |
| `weeklyHours` · `hoursExceptions` | 정기·날짜별 영업시간 배열. 정보가 없으면 각각 `[]` |
| `isOwner` | 내가 직접 등록한 장소(CUSTOM · 내 소유)면 `true`. 화면은 이 값으로 수정 · 삭제(`PATCH` · `DELETE /places/{placeId}`)를 보여 줍니다(#505) |
| `visits` · `discoveredFrom` · `relatedPostCount` · `hasPersonalRecords` | 지원하는 환경에서만 제공 |

백엔드 상세는 비인증 401, 잘못된 UUID 400, 미존재·볼 수 없는 PRIVATE·소프트 삭제 404를 반환합니다. 내가 만든 PRIVATE 장소(내 장소)와, 내가 볼 수 있는 게시물에 올라간 PRIVATE 장소는 200입니다(#312). 저장·취소는 기존 `/saved-places`를 사용합니다. 미지원인 개인 기록과 통계는 화면에서 생략합니다.

**내 장소 만들기 (#312)**

장소 직접 추가(`/places/new`)에서 지도로 지정한 위치에 내 장소를 만들고 내 지도에 저장합니다. 제보와는 별개입니다(공개 지도에 올리는 길은 내 지도 장소 카드의 제보, #311 · #517).

| 요청 | 본문 | 응답 |
| --- | --- | --- |
| `POST /places` | `{ name, lat, lng, category, description }` | 201 `PlaceDto` + `savedPlaceId` |

- 인증 회원을 소유자로 지정하며, 장소 생성과 내 지도 저장은 한 트랜잭션으로 처리합니다.
- 내 장소는 **항상 비공개**(`visibility: "PRIVATE"`, `isCustom: true`)로 만들어지고, 만들기 · 수정 모두 공개 범위를 고르지 않습니다(보내도 무시).
- **게시물에 올리면 그 게시물의 공개 범위를 따릅니다.** 공개 게시물이면 모두, 팔로워 공개면 팔로워, 나만 보기면 작성자만 게시물 · 장소 상세에서 그 장소를 보고 내 지도에 저장할 수 있습니다. 게시물이 지워지거나 숨겨지거나 차단 사이면 다시 안 보이고, 저장해 둔 회원의 목록에서도 빠집니다.
- 회원이 만든 내 장소를 바탕으로 공개 지도에 올리는 경로는 제보입니다. 승인 시 별도 SYSTEM · PUBLIC 장소를 만들고 원본은 그대로 둡니다(backend_blueprint 8.3 #6).
- 사진은 `imageUrl`로 받지 않고, 만든 뒤 저장 장소 사진(`POST /saved-places/{savedPlaceId}/photos`)으로 올립니다.
- 400: `SUBMISSION_NAME_REQUIRED` · `NAME_TOO_LONG`(40자) · `CATEGORY_REQUIRED` · `INVALID_CATEGORY` · `DESCRIPTION_TOO_LONG`(200자) · `INVALID_COORDINATES`
- 게시물 작성의 장소 연결과 링크 가져오기의 위치 바로잡기도 같은 API를 써서, 거기서 만든 장소도 내 지도에 저장됩니다.

**직접 등록한 장소 목록 · 수정 · 삭제 (#506 · #507 · #508)**

설정 > 직접 등록한 장소(`/places/mine`)의 목록과 수정 · 삭제(`/places/[placeId]/edit`)입니다.

| 요청 | 본문 | 응답 |
| --- | --- | --- |
| `GET /me/places` | | 200 `PlaceDto[]` |
| `PATCH /places/{placeId}` | `{ name?, category?, description? }` | 200 `PlaceDto` |
| `DELETE /places/{placeId}` | | 204 |

목록:

- 로그인 필수(비로그인 401). 내가 만든(`owner_id` = 나) CUSTOM 장소 중 삭제되지 않은 것만 돌려줍니다. 남의 장소 · SYSTEM 장소(내가 제보해 승인된 장소 포함) · 삭제된 장소는 빠집니다.
- 남이 공유한 장소를 가져와 만든 복제본(#509)도 내 장소라 나옵니다.
- **최신순**(만든 시각, 같으면 나중에 만든 장소 먼저)입니다. 페이지 없이 전부 돌려주고, 없으면 빈 배열입니다.
- 각 항목은 `isCustom: true`, `visibility: "PRIVATE"`, `businessHours: null`입니다. `imageUrl`은 장소 기본 사진이라 내 장소에는 보통 null이고, 개인 사진은 저장 장소 사진입니다.
- 장소별 태그(`/me/places/{id}/tags`)는 별개 API이고 아직 mock입니다.

수정 (#507):
- 로그인 필수(비로그인 401). **보낸 값만** 바꿉니다(없거나 `null`이면 그대로). 검사 규칙과 오류 코드는 내 장소 만들기와 같습니다: 이름 1~40자(`SUBMISSION_NAME_REQUIRED` · `NAME_TOO_LONG`), 카테고리(`CATEGORY_REQUIRED` · `INVALID_CATEGORY`), 설명 200자(`DESCRIPTION_TOO_LONG`). 이름 · 설명은 앞뒤 공백을 지웁니다.
- **설명을 빈 문자열(공백만 포함)로 보내면 지웁니다**(응답 `description: null`). 수정 화면은 세 값을 늘 보내므로 설명 칸을 비우면 지워집니다.
- 공개 범위는 받지 않습니다(보내도 무시, 항상 `PRIVATE`). 위치는 바꿀 수 없습니다.
- 내가 만든 삭제되지 않은 CUSTOM 장소만 고칠 수 있고, 남의 장소 · SYSTEM 장소 · 삭제된 장소 · 없는 id · 형식이 틀린 id는 모두 **404 `PLACE_NOT_FOUND`**입니다(장소가 있다는 사실을 숨김). 가져와 만든 복제본(#509)도 고칠 수 있고 원본은 그대로입니다.
- 장소 행을 잠그고 바꿔, 같은 장소의 수정이 동시에 와도 차례로 처리됩니다.
- 바꾼 이름 · 카테고리 · 설명은 이 장소를 가리키는 곳(내 지도, 이 장소를 올린 게시물 등)에 그대로 보입니다. 구매한 컬렉션 스냅샷은 값을 복사해 두므로 바뀌지 않습니다.

삭제 (#508):
- 로그인 필수(비로그인 401). 수정과 같이 내가 만든 삭제되지 않은 CUSTOM 장소만 지울 수 있고, 남의 장소 · SYSTEM 장소 · 이미 지운 장소 · 없는 id · 형식이 틀린 id는 모두 **404 `PLACE_NOT_FOUND`**입니다.
- 장소는 **소프트 삭제**(`deleted_at`)합니다. 여러 모듈의 FK가 장소를 가리켜 행을 지울 수 없습니다. 지운 장소는 장소 상세 · 지도 · 목록 어디에도 나오지 않습니다.
- 한 트랜잭션에서 함께 정리합니다.
  - **내 지도:** 이 장소의 저장 장소를 지웁니다. 그 저장 장소를 담은 내 컬렉션 구성 장소와 저장 장소 사진 연결도 함께 지워집니다(저장 장소 삭제와 같은 흐름).
  - **게시물:** 이 장소를 올린 게시물은 남고, 장소 연결만 빠집니다(장소를 고르지 않은 게시물과 같음). 사진 · 텍스트 항목의 장소도 비워집니다. 피드 지도 · 프로필 방문 지도에서도 그 장소가 빠집니다.
  - **일정:** 이 장소가 일정에서 빠지고, 남은 장소의 순서가 0부터 다시 매겨집니다. 그 장소의 방문 기록 · 고정 시간도 함께 사라지고, 다녀온 일정도 같습니다.
- 내 장소는 게시물 · 일정에 나만 걸 수 있어서(공개 장소 · 내가 만든 장소만), 정리되는 게시물 · 일정은 내 것뿐입니다.
- 남이 가져가 만든 복제본(#509)은 그 회원의 장소라 그대로 남습니다. 구매한 컬렉션 스냅샷은 값을 복사해 두어 바뀌지 않습니다.

#### 회원 장소 제보 (#311 · #519)

| 요청 | 본문 | 응답 |
| --- | --- | --- |
| `POST /place-submissions` | `{ sourcePlaceId, name, category, description? }` | 201 `PlaceSubmissionResponse`, 상태 `PENDING` |
| `GET /saved-places` | 없음 | 기존 저장 목록 항목에 `canSubmitPlace: boolean`, `submissionStatus?: "PENDING" \| "APPROVED" \| "REJECTED"` · `submissionRejectReason?: string`(#519) 추가 |
| `GET /admin/place-submissions` · `GET /admin/place-submissions/{id}` | 없음 | 200 제보 배열(페이지 없음) · 제보 상세 |
| `POST /admin/place-submissions/{id}/approve` · `POST /admin/place-submissions/{id}/reject` | 승인 없음 · 반려 `{ reason }` | 200 갱신한 제보 |

- `sourcePlaceId`는 본인 소유의 활성 CUSTOM · PRIVATE 원본 장소 공개 UUID입니다. `name`은 필수(최대 40 Unicode 코드 포인트), `category`는 등록된 카테고리 코드, `description`은 선택(최대 200 코드 포인트)입니다. 서버는 인증된 회원과 원본 주소 · 좌표를 사용합니다. 개인 메모 · 사진은 포함하지 않으며 신규 제보의 `imageUrl`은 `null`입니다.
- `PlaceSubmissionResponse`는 `id`(제보 id 문자열), `name`, `category`, `address`, `lat`, `lng`, `description`, `imageUrl`, `submitter`(`{ id, username, nickname }` 또는 `null`), `submittedAt`, `status`, `reviewedAt`, `rejectReason`, `placeId`를 반환합니다. 접수 시 `reviewedAt` · `rejectReason` · `placeId`는 `null`입니다. 승인 결과의 `placeId`는 새 SYSTEM · PUBLIC 장소의 공개 UUID입니다. 반려는 사유와 심사 시각을 남기고 같은 원본의 재제보를 허용합니다.
- `canSubmitPlace`는 원본 소유권 · 활성 상태 · 장소 유형/공개 범위와 대기 · 승인 제보를 기준으로 일괄 계산합니다. 이 필드는 저장 목록 항목과 장소 상세(`GET /places/{placeId}`)의 `saved`(#524)에 포함되고, 수정 응답에는 생략될 수 있습니다. 서버는 접수 시 자격을 다시 검사합니다.
- `submissionStatus`(#519)는 본인 소유 원본 장소를 대상으로 한 **가장 최근 제보**(접수 시각 → id 역순)의 상태입니다. 제보한 적이 없거나 남의 장소면 필드를 생략합니다. 반려 뒤 다시 제보하면 새 제보의 상태가 됩니다. `canSubmitPlace`와 같이 저장 목록과 장소 상세의 `saved`(#524)에만 있고 수정 응답에는 없습니다. 프론트는 모르는 값을 생략과 같이 다룹니다.
- `submissionRejectReason`(#519)은 가장 최근 제보가 `REJECTED`일 때만 관리자가 남긴 반려 사유(최대 200 코드 포인트)를 담고, 그 밖에는 생략합니다. 다시 제보하면 새 제보 기준이라 지난 사유는 사라집니다. 제보한 회원 본인의 저장 목록 · 장소 상세 `saved`에만 나옵니다.
- 장소 상세(#524)는 내가 저장한 장소일 때만(`saved`가 있을 때만) 위 세 필드를 저장 목록과 같은 규칙으로 붙입니다. 제보 화면이 저장 목록에서 원본을 찾기 때문에, 저장하지 않은 내 장소는 `saved: null` 그대로입니다.
- 기존 인증 쿠키와 CSRF 계약(5.3)을 사용합니다. 제보자와 심사자는 요청 본문에서 받지 않습니다. 오류 형식은 `{ status, code, message }`입니다. 누락 · 잘못된 원본 UUID 및 원본 UUID 없는 기존 좌표 기반 요청은 400 `INVALID_INPUT`, 접근 불가 원본은 404 `PLACE_NOT_FOUND`, 중복 제보는 409 `PLACE_SUBMISSION_ALREADY_EXISTS`, 재심사는 409 `ALREADY_REVIEWED`입니다. 반려 사유는 필수이고 최대 200 Unicode 코드 포인트입니다. 이름 · 카테고리 · 설명 · 좌표 검증은 위 직접 추가와 같은 코드로 응답합니다.

**저장 장소 사진 (#292)**

내가 저장한 장소(SYSTEM 장소 포함)에 기본 사진과 별개로 내 사진을 둡니다. 지금은 장소당 1장입니다.

| 요청 | 본문 | 응답 |
| --- | --- | --- |
| `POST /saved-places/{savedPlaceId}/photos` | `{ mediaId }` (`POST /media/presigned`에 `purpose: "SAVED_PLACE"`로 올리고 확인을 마친 사진) | 201 `{ id, url, createdAt }` |
| `DELETE /saved-places/{savedPlaceId}/photos/{photoId}` | 없음 | 204. 사진 파일까지 지움 |
| `PUT /saved-places/{savedPlaceId}/photos/{photoId}` | `{ mediaId }` (새 사진, 올리는 방법은 등록과 같음) | 200 `{ id, url, createdAt }`. 사진 id는 그대로이고 `url` · `createdAt`이 바뀜. 실패하면 기존 사진이 그대로 남고, 성공하면 기존 사진 파일을 지움 |
| 저장 장소 응답(`GET` · `PATCH /saved-places`, `GET /places/{placeId}`의 `saved`) | — | `photo: { id, url, createdAt } \| null` |

**남의 내 장소 가져오기 (#509)**

- 게시물에 올라온 남의 내 장소(CUSTOM · PRIVATE)를 `POST /saved-places`로 저장하면, 원본이 아니라 **내 소유의 비공개 복제본**(같은 이름 · 주소 · 위치 · 카테고리 · 설명)을 만들어 저장합니다. 응답의 `createdPlaceIds` · `linkedPlaceIds`는 요청한 원본 id이고, 같은 장소를 다시 저장하면 같은 복제본에 연결(`linkedPlaceIds`)합니다. SYSTEM 장소와 내가 만든 장소는 그대로 저장합니다.
- 복제본은 내 장소라 원래 게시물 · 원래 장소가 지워지거나 볼 수 없게 돼도 남고, '직접 등록한 장소'(`/me/places`)에도 나와 수정 · 삭제할 수 있습니다. 저장 출처(게시물)는 그대로 남습니다.
- 저장 장소 응답에 `copiedFromPlaceId: string | null`(복제본이면 원본 장소 공개 id)을 추가합니다. 화면은 원래 게시물의 장소(원본 id)도 이 값으로 "저장됨"을 판단하고, `GET /places/{원본 id}`의 `saved`에도 내 복제본 저장 기록이 옵니다.

`url`은 서명된 주소라 응답마다 새로 받습니다. 오류는 404 `SAVED_PLACE_NOT_FOUND`(없거나 남의 저장 장소), 사진 확인 오류(404 `MEDIA_NOT_FOUND` · 400 `MEDIA_NOT_UPLOADED` · 400 `MEDIA_PURPOSE_MISMATCH` · 409 `MEDIA_UPLOAD_FAILED`), 409 `SAVED_PLACE_PHOTO_LIMIT`(이미 사진이 있음), 409 `PHOTO_ALREADY_ATTACHED`, 삭제 · 바꿀 사진이 없거나 그 저장 장소의 사진이 아니면 404 `SAVED_PLACE_PHOTO_NOT_FOUND`입니다(#293). 바꾸기에서 지금 사진과 같은 사진을 보내도 409 `PHOTO_ALREADY_ATTACHED`입니다.

화면(#301): 내 지도 > 선택 관리에서 한 곳을 골라 사진 올리기 · 바꾸기 · 삭제, 장소 직접 추가에서 검색한 장소를 저장한 뒤 사진 추가(건너뛰기 가능). 화면은 내 사진을 먼저, 없으면 장소 기본 사진을 보여 줍니다. 사진 바꾸기는 업로드 → `PUT`(바꾸기) 한 번입니다. 삭제 → 등록으로 나누면 등록이 실패할 때 기존 사진이 이미 지워져 있어서, 서버가 한 트랜잭션에서 바꿉니다(#310 리뷰).

### 5.12 채팅 장소 (장소 참조, #236)

채팅에 장소를 보내면 메시지에는 **장소 id만** 저장하고, 카드는 볼 때마다 **지금 장소 정보**로 보여 줍니다. 게시물이 장소를 연결하는 방식과 같아서 카드에서 장소 상세 · 내 지도 저장으로 바로 이어집니다.

| 단계 | 요청 | 결과 |
| --- | --- | --- |
| 보내기 | STOMP `/app/dm.send`의 `attachment: { type: "PLACE", placeId }` (5.9). 글은 선택 | `MESSAGE_CREATED` |

**받기:** 메시지(`MessageDto`, 내역 · 마지막 메시지 · `MESSAGE_CREATED` 모두)의 `attachment`는 아래 형식입니다. `place`는 장소 화면과 같은 `PlaceDto`이고, 영업시간(`businessHours`)은 장소 상세에만 있어 `null`입니다.

```json
{ "type": "PLACE", "place": { "id": "장소 공개 id", "name": "…", "address": "…", "region": "…", "lat": 37.5, "lng": 127.0,
  "category": "CAFE", "isCustom": false, "visibility": "PUBLIC", "description": null, "imageUrl": null, "businessHours": null } }
```

- **`place`가 `null`이면 "찾을 수 없는 장소"** 로 보여 줍니다. 장소를 지웠거나(soft delete · 실제 삭제) 공개가 아니게 된 경우입니다. 메시지와 글은 그대로 남습니다.
- 대화방 모두에게 같은 카드가 보이도록 보는 사람에 따라 다르게 하지 않습니다. 그래서 비공개로 바꾼 내 장소도 나에게 "찾을 수 없는 장소"입니다.
- 장소는 공개 데이터라 사진(5.10)처럼 서명된 주소나 열기 API가 없습니다.

### 5.13 채팅 게시물 공유 (보는 사람마다, #241)

게시물을 보내면 메시지에는 **게시물 id만** 저장하고, 카드는 볼 때마다 **보는 사람의 권한으로** 보여 줍니다. 게시물은 전체 · 팔로워 · 나만 공개가 있어서 같은 대화방이라도 사람마다 보이는 것이 다릅니다.

| 단계 | 요청 | 결과 |
| --- | --- | --- |
| 보내기 | STOMP `/app/dm.send`의 `attachment: { type: "POST", postId }` (5.9). 글은 선택. 보내는 사람이 볼 수 있어야 함 | `MESSAGE_CREATED` (받는 사람마다 그 사람 기준의 카드) |

**받기:** 메시지(`MessageDto`, 내역 · 마지막 메시지 · `MESSAGE_CREATED` 모두)의 `attachment`는 아래 형식입니다. `author`는 메시지의 `sender`와 같은 `UserSummaryDto`입니다.

```json
{ "type": "POST",
  "author": { "id": "작성자 공개 id", "username": "…", "nickname": "…", "profileImageUrl": null },
  "post": { "id": "77", "imageUrl": "/api/v1/feeds/77/cover | null", "excerpt": "본문의 첫 줄" } }
```

- `imageUrl`은 **바뀌지 않는 게시물 대표 사진 주소**입니다(사진이 없으면 null). `GET /feeds/{feedId}/cover`는 게시물 상세와 같은 기준으로 볼 수 있으면 첫 사진의 서명된 저장소 주소(1시간 유효)로 **302**하고 `Cache-Control: private, max-age=1500`을 붙입니다. 볼 수 없으면 상세와 같은 오류, 확인이 끝난 사진이 없으면 404 `FEED_PHOTO_NOT_FOUND`입니다. 비로그인도 전체 공개 글이면 열립니다(링크 미리보기에도 쓸 수 있음).

- **볼 수 있는지는 게시물 상세와 같은 기준**입니다. 지우지 않았고, 작성자 본인이거나, 작성자와 차단 사이가 아니고 숨김이 아니면서 전체 공개이거나 팔로워 공개이고 작성자를 팔로우하는 경우입니다.
- `excerpt`는 본문의 **첫 줄을 100자까지** 자른 값입니다. 카드는 한 줄만 보여 주므로 본문 전체를 메시지마다 싣지 않습니다. 본문이 없으면 빈 문자열입니다.
- **볼 수 없으면 `post: null`("볼 수 없는 게시물")이고, `author`는 그대로 줍니다.** 카드 위에 작성자 프로필을 피드처럼 보여 줘서, 눌러서 프로필로 가 팔로우할 수 있게 합니다. 예를 들어 팔로워 공개 글을 작성자를 팔로우하지 않는 사람에게 보내면 그 사람에게는 작성자만 보입니다. 나중에 팔로우하면 카드가 보입니다(보낼 때 정하지 않고 볼 때마다 판단).
- **작성자와 차단 사이면(누가 차단했든) `author` · `post` 모두 `null`입니다.** 차단 사이에서는 게시물도 프로필 카드도 보여 주지 않습니다. 차단을 풀면 다시 보입니다(볼 때마다 판단).
- 게시물을 실제로 지우면 메시지와 글은 남고 `author` · `post` 모두 `null`입니다(`ON DELETE SET NULL`).

### 5.14 채팅과 회원 차단 (#256)

차단 효과는 양방향이지만, **누가 차단했는지에 따라 알리는 방식이 다릅니다.** 팔로우와 같은 규칙입니다. 내가 차단했으면 해제하라고 안내하고, 상대가 나를 차단했으면 그 사실을 드러내지 않습니다.

| 상황 | 내가 차단함 | 상대가 나를 차단함 |
| --- | --- | --- |
| 1:1 열기 `POST /conversations/direct`, 대화방이 없을 때 | 409 `CANNOT_CHAT_BLOCKED` (만들지 않음) | 404 `USER_NOT_FOUND` (없는 회원처럼) |
| 1:1 열기, 대화방이 이미 있을 때 | 200, 그대로 열림 (내역 보임) | 200, 그대로 열림 |
| 1:1에서 보내기 STOMP `/app/dm.send` | 409 `CANNOT_CHAT_BLOCKED` | 평소처럼 보내짐(확인 · 안 읽음 그대로). 차단한 사람에게는 숨김 |
| 그룹 만들기 · 초대 (초대받는 사람과 나 사이) | 409 `CANNOT_CHAT_BLOCKED` | 404 `USER_NOT_FOUND` |
| 프로필 `GET /users/{username}` (#179) | 200, `isBlocked: true`(서로 차단도 이쪽). 화면은 프로필 정보와 차단 해제 버튼만 (게시물 · 컬렉션 · 팔로우 · 메시지 숨김) | 404 `USER_NOT_FOUND` (없는 회원처럼) |

- **이미 있는 1:1 대화방은 목록에 남고 내역도 보입니다.** 차단한 쪽은 보내지 못하고(입력창 대신 차단 해제), 차단당한 쪽은 평소처럼 보낼 수 있습니다. 차단을 풀면 다시 주고받습니다.
- **차단 중에 보낸 메시지는 차단 사이인 상대에게 숨깁니다(1:1 · 그룹 같음).** 보낸 사람 화면에서는 평소처럼 보내지고 "1"(안 읽음)이 남아 차단 사실이 드러나지 않습니다. 숨긴 상대에게는 실시간으로도, 내역 · 목록 · 안 읽은 수 · 사진에서도 보이지 않고, **차단을 풀어도 계속 보이지 않습니다.** 차단 전 메시지, 차단을 푼 뒤의 메시지, 안내 메시지(만들기 · 초대 · 나가기 · 이름 변경)는 서로 보입니다.
- 차단한 쪽의 보내기 오류는 `/user/queue/errors`로 옵니다(5.9). 차단 전에 저장된 메시지를 같은 `clientMessageId`로 다시 보내면 차단과 관계없이 그 메시지로 다시 확인합니다.
- **`ConversationDto.blockedByMe`:** 1:1 상대를 내가 차단했으면 `true`입니다. 프론트는 입력창 대신 "차단한 회원이에요" 안내와 차단 해제 버튼(`DELETE /users/{username}/block`)을 보여 줍니다. 그룹과, 상대가 나를 차단한 경우는 `false`입니다.
- **그룹 안에서는 보내기를 막지 않습니다.** 차단 사이인 두 사람이 서로 보낸 글만 위처럼 숨기고, 다른 참여자는 모두 봅니다.
- 만들기 · 초대는 초대하는 사람과 초대받는 사람 사이만 봅니다. 초대받는 사람과 이미 있는 다른 참여자 사이의 차단은 보지 않습니다(초대하는 사람에게 남의 차단이 드러나므로).
- 공유한 게시물 카드의 차단 처리는 5.13입니다.

### 5.16 앱 안 알림 (#319)

팔로우 · 좋아요 · 댓글을 받은 회원과 방문할 날이 다가온 일정의 주인에게 알림 목록(`/notifications`)과 종 아이콘 점으로 알립니다. 푸시는 5.21이고, 알림 설정(`/me/notification-settings`)은 푸시에만 적용할 값이라 앱 안 알림 목록에는 적용하지 않습니다.

| 기능 | Method · 경로 | 성공 응답 |
| --- | --- | --- |
| 목록 | `GET /notifications?cursor=&size=` (size 1~50, 기본 20) | 200 `{ items: NotificationDto[], nextCursor }` 최근 순 |
| 안 읽은 수 | `GET /notifications/unread-count` | 200 `{ count }` |
| 하나 읽음 | `PATCH /notifications/{notificationId}/read` | 204. 이미 읽었어도 204, 내 알림이 아니면 404 `NOTIFICATION_NOT_FOUND` |
| 전체 읽음 | `POST /notifications/read-all` | 204 |

**종류**

| `type` | 언제 · 누구에게 | `postId` | `commentId` · `commentText` |
| --- | --- | --- | --- |
| `FOLLOW` | 나를 팔로우함 | null | null |
| `FEED_LIKE` | 내 게시물을 좋아함 | 그 게시물 | null |
| `COMMENT` | 내 게시물에 댓글 · 답글을 담 (답글이 내 댓글에 단 것이면 `COMMENT_REPLY`만) | 그 게시물 | 새 댓글 |
| `COMMENT_REPLY` | 내 댓글에 답글을 담 | 그 게시물 | 새 답글 |
| `COMMENT_LIKE` | 내 댓글을 좋아함 | 그 게시물 | 내 댓글 |
| `PLAN_REMINDER` | 내 일정의 방문할 날이 다가옴 (#479, 아래 '일정 알림'). `actor`는 null | null | null |

- `NotificationDto`: `{ id, type, actor: UserSummaryDto | null, postId, commentId, commentText, postHasPhoto, plan, read, createdAt }`. `id` · `commentId`는 문자열, `postId`는 게시물 공개 id입니다. `actor.nickname`은 이름이고 없으면 아이디입니다. `actor`는 일정 알림만 null입니다. `plan`은 일정 알림의 `{ id(일정 공개 id), title, date(YYYY-MM-DD) }`이고 다른 알림은 null입니다.
- **문구와 이동 경로는 프론트가 `type`으로 만듭니다.** 서버는 문구를 저장하지 않습니다. `commentText`는 댓글 본문의 첫 줄을 100자까지 자른 값이고, `postHasPhoto`가 true이면 게시물 대표 사진(`/feeds/{postId}/cover`)을 보여 줄 수 있습니다.
- **숨긴 댓글(#233):** `CommentDto.hidden: true`. 작성자 본인과 관리자가 아니면 `author` · `content`가 `null`이고, 화면은 "숨김 처리된 댓글입니다" 자리만 보여 줍니다(메뉴 · 답글 달기 없음). 본인에게는 내용과 "숨김 처리됨"을 보여 주고 삭제만 할 수 있습니다. 수정 · 답글 · 좋아요는 400 `COMMENT_HIDDEN`, 댓글 수에는 포함합니다.
- **내 북마크 목록(#420):** `GET /api/v1/me/bookmarked-feeds?cursor=&limit=`(로그인 필수, limit 1~50) → 게시물 목록과 같은 `{ feeds, nextCursor, hasNext }`. 북마크한 시각 최신순이고, 지금 볼 수 없는 글은 빠지되 북마크는 남습니다.
- **탈퇴한 사용자(#103):** 작성자가 탈퇴 유예 또는 탈퇴 회원이면 `author`는 `{ id: null, username: "탈퇴한 사용자", nickname: "탈퇴한 사용자", profileImageUrl: null, region: null }`이고 내용은 그대로입니다. 화면은 `author.id`가 null이면 프로필 링크와 답글의 `@아이디`를 넣지 않습니다.
- **댓글 알림은 그 댓글로 바로 갑니다.** 화면은 `/posts/{postId}?comment={commentId}`로 열고, 댓글 시트에서 `GET /feeds/{postId}/comments/{commentId}`(200 `{ comment: CommentDto, reply: CommentDto | null }`)로 받은 댓글을 맨 위에 강조합니다. 답글이면 `comment`가 원래 댓글(지웠으면 `deleted: true`), `reply`가 그 답글입니다. 댓글 목록과 같은 기준으로 볼 수 없으면 404 `COMMENT_NOT_FOUND`이고, 화면은 "알림의 댓글이 지워졌거나 볼 수 없어요"만 보여 줍니다.
- **보이는 알림:** 한 사람이 있으면 정상(ACTIVE) 회원이고 나와 차단 사이가 아니며(누가 차단했든), 대상 댓글이 지워지거나 숨겨지지 않았고, 대상 게시물이 지워지거나 숨겨지지 않았으면서 내가 아직 볼 수 있는 것(게시물 상세와 같은 공개 범위 기준)만 목록에 나옵니다. 일정 알림은 그 일정을 지우면 빠집니다(다녀온 일정이 되어도 남음). **안 읽은 수도 같은 기준**이라 목록에 없는 알림이 점에 세어지지 않습니다. 조건이 풀리면(차단 해제 · 팔로우) 다시 보입니다.
- 내가 나에게 한 일은 알리지 않습니다. 팔로우 · 좋아요는 같은 사람이 취소했다가 다시 해도 알림이 하나만 남고, 취소해도 알림은 지우지 않습니다. 댓글은 쓸 때마다 하나씩 생깁니다.
- 메시지는 알림 목록에 넣지 않습니다(대화 목록의 안 읽음 표시). 구매 · 크리에이터 알림은 후속입니다.
- **일정 알림 (#479):** 회원이 고른 시각(알림 설정의 `planReminderTime`, 기본 전날 20시, 한국 시간)에 그 날 방문할 일정을 알립니다.
  - 대상: 계획 중(`PLANNING`) · 계획 완료(`UPCOMING`) 일정 중 보이는 장소(일정 화면과 같은 기준)가 1곳 이상인 것. 다녀온 일정(`DONE`)과 알릴 시각 뒤에 만들었거나 날짜를 옮긴 일정은 알리지 않습니다(저녁에 내일 일정을 만들거나 내일로 옮기자마자 알림이 오지 않게).
  - 일정 하나에 한 번만 알립니다. 알린 뒤 알림 시각을 바꾸거나 제목 · 장소 · 상태를 고쳐도 다시 알리지 않습니다.
  - **날짜를 옮기면 (#495)** 그 일정의 일정 알림을 목록에서 지우고, 새 날짜의 알릴 시각에 다시 알립니다(옛 알림을 남기면 목록이 지금 날짜를 보여 줘 헷갈리므로). 이미 보낸 푸시는 회수하지 않습니다.
  - 서버는 매시 정각에 확인합니다. 배포 · 재시작으로 그 시각을 놓치면 3시간 안의 다음 확인에서 보냅니다.
  - 다른 알림처럼 일정 알림(`planReminder`) 스위치는 푸시에만 적용합니다. 꺼도 목록에는 남습니다.
  - 화면 문구는 알림을 만든 날(한국 시간)과 `plan.date`를 비교해 `내일 “{제목}” 일정이 있어요.` · `오늘 “{제목}” 일정이 있어요.`(그 밖은 `12월 8일 …`)이고, 누르면 `/plans/{plan.id}`로 갑니다.
- **실시간:** 새 알림이 생기면 받는 사람의 `/user/queue/notifications`로 `{ "type": "NOTIFICATION_CREATED" }`가 옵니다(5.9의 연결을 같이 씀). 내용은 싣지 않으므로 받으면 안 읽은 수 · 목록을 HTTP로 다시 불러옵니다. 끊긴 동안의 소식은 다시 오지 않으니 다시 연결되면 안 읽은 수를 다시 불러옵니다.
- 탈퇴한 회원이 익명화되면 그 회원이 받은 알림과 그 회원이 한 일의 알림을 지웁니다.

---

### 5.17 크리에이터 신청과 심사 (현재 구현)

이 절은 현재 구현 계약입니다. 팀 ERD·API 명세 승인이나 배포 승인이 끝났다는 뜻은 아닙니다. 경로·오류·테이블은 [backend_blueprint.md](backend_blueprint.md)의 크리에이터 신청·심사 구현 현황, 화면·실행 모드는 [frontend_blueprint.md](frontend_blueprint.md) 8.10을 따릅니다. 스키마 파일은 `V51__create_creator_application_tables.sql`입니다.

**구현된 범위:** 관리자 목록·대기 건수·승인·반려, 회원 신청·결과·이력·재신청, 자격 1건 생성, 승인 시 기본 등급 `일반`(수수료율 0.30, 임시), 정산 계좌 등록·조회, 계좌 없는 신청·승인 거절, 역할별 심사, 제재 회원의 심사 제한, 탈퇴 회원의 목록 제외와 신청 본문 비식별화, 감사 로그, 조건부 갱신에 의한 동시 심사 방지, 화면의 동기 중복 클릭 방지.

**연결 범위:** 관리자 등급과 구매 수수료, 유료 판매는 5.22를 따릅니다. 구매 시점 수수료 스냅샷은 그대로입니다. 관리자의 자격 정지·해제·회수, 프로필 배지, 실제 정산 지급, 심사 결과 알림, 예금주 실명 확인은 후속입니다. `SUSPENDED`는 자격 상태 값으로만 있고 정지 API는 없습니다.

신청 회차 상태는 `PENDING` · `APPROVED` · `REJECTED`입니다. 자격 상태는 `APPROVED` · `SUSPENDED`입니다. 본인 조회 상태는 `NONE` · `PENDING` · `APPROVED` · `REJECTED` · `SUSPENDED`입니다. 본인 조회 응답의 `feeRate`는 자격에 연결된 등급의 수수료율입니다. 값은 0 이상 1 이하 소수이고, 자격이 없거나 등급이 없으면 null입니다. 관리자 목록 필터는 `PENDING` · `REVIEWED`입니다. `NONE`과 `REVIEWED`는 DB에 저장하는 신청 상태가 아닙니다. `REVIEWED`는 `APPROVED`와 `REJECTED` 회차를 함께 봅니다.

상태 전이:

```text
NONE → PENDING → APPROVED
NONE → PENDING → REJECTED → 새 공개 UUID의 PENDING → APPROVED 또는 REJECTED
```

반려된 회차를 `PENDING`으로 되돌리지 않습니다. 재신청은 새 공개 UUID와 새 회차입니다. 이전 반려 사유는 남습니다. 신청과 승인 모두 정산 계좌가 없으면 409 `PAYOUT_ACCOUNT_REQUIRED`입니다. 반려는 계좌가 없어도 됩니다. 승인은 자격 1건, 기본 등급, 자격 이력 1건을 만들고, 기본 등급이 없으면 그 트랜잭션이 롤백됩니다. 반려는 자격과 자격 이력을 만들지 않습니다. `SUSPENDED` 자격이 있으면 신청과 재신청을 하지 않습니다. `GET /me/creator`의 `account`는 마스킹 계좌와 `updatedAt` 또는 null이고, `feeRate`는 연결된 등급 또는 null입니다. 복호화 실패는 500입니다. 회원 계정 인증을 통과한 경우 크리에이터 자격 SUSPENDED 상태에서도 계좌 등록·변경을 할 수 있고 자격 상태는 그대로입니다.

| 회원·자격 | 신청 | 관리자 목록·count |
| --- | --- | --- |
| ACTIVE, 자격 없음, 대기 신청 없음 | 가능 | — |
| ACTIVE, PENDING 신청 있음 | 불가 (`ALREADY_PENDING`) | 포함, `reviewable=true` |
| REJECTED 이력만 있음 | 즉시 재신청 | 완료 목록에 이전 회차 |
| APPROVED 자격 | 불가 (`ALREADY_CREATOR`) | — |
| SUSPENDED 자격 | 불가 | 기존 회차는 정책에 따라 조회 |
| SUSPENDED · BANNED 계정의 기존 PENDING | 불가 | 포함, `reviewable=false` |
| 탈퇴 유예 · 탈퇴 완료 | 불가 | 제외. 완료 시 본문 비식별화 |

| 역할 | 목록 | count | 승인·반려 |
| --- | --- | --- | --- |
| 활성 SUPER_ADMIN · OPERATOR | 가능 | 가능 | 가능. 대상이 PENDING이고 `reviewable=true`일 때만 |
| 활성 STAFF | 불가 (403 `FORBIDDEN`, 5.28) | 불가 | 불가 |
| 비활성 관리자 · 비인증 | 불가 | 불가 | 불가 |

화면의 버튼 숨김은 UX입니다. 인가는 백엔드가 합니다.

---

### 5.18 AI 링크 가져오기 (#333)

블로그 · 웹페이지 링크(또는 붙여넣은 본문)에서 장소를 뽑아 후보로 보여 줍니다. 서버가 본문을 가져오고(수집), Gemini가 장소 이름 · 주소 · 동네를 정리하고(추출), 우리 DB의 공개 장소와 맞춥니다(매칭). 분석은 비동기 작업이라 화면은 상태를 polling합니다. **고른 후보의 저장은 이 API가 아니라 저장 장소 API(`POST /saved-places`, `source: { type: "LINK_IMPORT", refId: 원문 URL }`)로 합니다.** 모두 로그인이 필요하고 내 작업만 다룹니다.

| 기능 | Method · 경로 | 성공 응답 |
| --- | --- | --- |
| 시작 | `POST /place-imports` `{ url }` 또는 `{ text }` (하나만) | 201 `ImportJobDto`. 보통 `RUNNING` · `step: 0`. 같은 링크의 24시간 안 결과가 있으면 다시 분석하지 않고 바로 `DONE` |
| 상태 · 결과 | `GET /place-imports/{jobId}` | 200 `ImportJobDto`. `DONE`일 때만 `candidates`가 있음 |
| 그만두기 | `DELETE /place-imports/{jobId}` | 204. 이미 끝났으면 그대로 두고 204 |

- `ImportJobDto`: `{ id, source: { type: "URL" | "TEXT", value }, status, step, totalSteps: 4, failureCode, failureReason, candidates: ImportCandidateDto[] }`. `id`는 문자열(본인만 쓰는 내부 id). `source.value`는 링크 그대로, 텍스트는 앞 100자입니다.
- `status`: `RUNNING` → `DONE` · `FAILED` · `CANCELED` 중 하나로 끝납니다. `step`은 1 수집 · 2 추출 · 3 매칭 · 4 마무리(끝)입니다. 링크 분석은 보통 몇 초 ~ 15초 걸립니다.
- `FAILED`면 `failureCode`와 화면에 그대로 보여 줄 `failureReason`이 옵니다: `SOURCE_BLOCKED`(내부 주소 등) · `SOURCE_UNREACHABLE` · `SOURCE_NOT_FOUND`(로그인 필요 · 비공개 · 삭제) · `SOURCE_NOT_SUPPORTED`(웹페이지가 아님) · `CONTENT_EMPTY`(본문 없음) · `EXTRACTION_BUSY`(AI 서버가 붐빔: 서버가 2 · 5 · 10초 기다리며 3번 더 시도한 뒤에도 붐빌 때) · `EXTRACTION_FAILED` · `EXTRACTION_UNAVAILABLE` · `TIMEOUT` · `UNKNOWN`. 링크 실패는 텍스트 붙여넣기로 다시 하도록 안내합니다.
- `ImportCandidateDto`: `{ tempId, extractedName, extractedAddress, evidence, matchedPlace: PlaceDto | null, alternatives: PlaceDto[], confidence, needsReview, duplicateOf, alreadySaved, geocodedLocation: { lat, lng, roadAddress } | null }`
  - `extractedAddress`: 본문의 주소를 "시도 시군구 도로명 건물번호"로 정리한 값. 본문에 주소가 없으면 동네 이름, 그것도 없으면 null. 본문에 없는 주소는 만들지 않습니다.
  - `matchedPlace`: 자동으로 확인된 장소. **확인이 필요하면(`needsReview: true`) null**이고, `alternatives`에 비슷한 장소가 일치도 순으로 옵니다(맨 앞이 가장 비슷함, 없으면 빈 목록 → 위치 바로잡기).
  - **도로명주소(도로명 · 건물번호 · 지역)가 같은 장소만 자동으로 확인합니다.** 지번주소는 도로명주소로 바꿔 비교합니다. 주소가 다르거나, 주소가 없거나, 동네 이름뿐이라 비교할 수 없으면 이름이 같아도 확인 필요입니다. 같은 건물이어도 이름이 일부만 겹치면, 같은 브랜드의 지점으로 볼 수 있을 때만 확인합니다. 화면은 확인된 장소의 도로명주소를 보여 줍니다. 자세한 기준과 일치도(`confidence`) 계산은 backend_blueprint 5.3.4입니다.
  - `duplicateOf`: 같은 글에서 먼저 나온 같은 장소 후보의 `tempId`(목록에서 뺌). `alreadySaved`: 확인된 장소가 이미 내 지도에 있음.
  - `PlaceDto`는 저장 장소 응답의 `place`와 같은 모양입니다.
  - `geocodedLocation`: 우리 DB에서 확인되지 않았고 주소가 있는 후보만, 그 주소를 행정안전부 도로명주소 API로 바꾼 위치(WGS84)입니다. **건물 기준**이라 실제 매장 위치와 조금 다를 수 있어, 화면은 이 위치를 지도에 보여 주고 사용자가 확인하면 내 장소 등록(`POST /places`)으로 저장합니다. 자동으로 장소를 만들거나 저장하지 않습니다. 주소에 맞는 건물이 여러 곳이거나, 찾지 못했거나, 호출에 실패하면 null이고 사용자가 지도에서 직접 지정합니다.
- **매칭 대상은 우리 DB의 공개 장소(SYSTEM)뿐입니다.** 외부 지도 API는 쓰지 않습니다. 매칭 대상은 상가(상권)정보 CSV로 넣은 SYSTEM 장소입니다(#455, 서울 일부 · 대전 약 5.6만 곳). 적재 스크립트를 실행하지 않은 DB에서는 대부분 확인 필요가 됩니다.
- **지원 링크:** 일반 웹페이지와 네이버 블로그(PC · 모바일 · 짧은 주소). 로그인이 필요하거나 화면을 JS로만 그리는 곳(인스타그램 등)은 본문이 없어 `CONTENT_EMPTY` · `SOURCE_NOT_FOUND`가 되므로 텍스트 붙여넣기를 씁니다.
- 오류(요청 단계): 400 `IMPORT_SOURCE_REQUIRED` · `IMPORT_SOURCE_CONFLICT`(둘 다 보냄) · `INVALID_IMPORT_URL`(http(s)가 아님) · `IMPORT_TEXT_TOO_LONG`(20,000자), 404 `IMPORT_JOB_NOT_FOUND`(없거나 남의 작업, 숫자가 아닌 id), 429 `IMPORT_ALREADY_RUNNING`(진행 중 2개) · `IMPORT_DAILY_LIMIT`(하루 30번, 한국 시간 0시 기준. 결과를 재사용한 요청은 세지 않음). 내가 24시간 안에 같은 링크로 끝낸 작업이 있으면 새 작업을 만들지 않고 그 작업(같은 `id`)을 201로 돌려줍니다.
- 후보는 읽을 때마다 지금 장소 상태를 반영합니다. 그사이 지워졌거나 공개가 끝난 장소는 `matchedPlace` · `alternatives`에서 빠지고, 확인된 장소가 빠진 후보는 `needsReview: true`가 됩니다.
- 끝난 작업은 30일 뒤 지웁니다. 3분 넘게 진행이 멈춘 작업은 `TIMEOUT` 실패가 됩니다.

---

### 5.19 일정 (#342)

일정은 **본인만** 봅니다. 남의 일정은 어느 API든 404 `PLAN_NOT_FOUND`이고(있다는 사실도 숨김), 공유는 링크 대신 문구로 합니다(프론트 9.3). 모두 로그인이 필요하고 쓰기는 CSRF 헤더가 필요합니다.

| 할 일 | 요청 | 응답 |
| --- | --- | --- |
| 목록 | `GET /plans` | 200 `PlanDto[]`, 날짜순 |
| 만들기 | `POST /plans { title, date, region, memo, items: [{ placeId, fixedTime }] }` | 201 `PlanDto`, 상태 `PLANNING` |
| 상세 | `GET /plans/{planId}` | 200 `PlanDto` |
| 장소 목록 저장 | `PUT /plans/{planId} { items: [{ id, placeId, fixedTime }] }` | 200 `PlanDto`. 목록 전체를 보냄(순서 · 고정 시간 · 넣기 · 빼기). `id`가 기존 항목이고 장소가 같으면 그 항목을 유지하고, 새로 넣은 곳은 임시 id(`tmp-…`)나 null |
| 계획 완료 · 다시 수정 | `PUT /plans/{planId} { status: "UPCOMING" \| "PLANNING" }` | 200 `PlanDto`. `title`도 같은 요청으로 바꿀 수 있음 |
| 날짜 바꾸기 (#495) | `PUT /plans/{planId} { date: "YYYY-MM-DD" }` | 200 `PlanDto`. 상태는 그대로. 다녀온 일정은 409 `PLAN_DONE`. 날짜가 바뀌면 일정 알림을 새 날짜에 다시 보냄(5.16) |
| 삭제 | `DELETE /plans/{planId}` | 204. 내 지도의 저장 · 방문 표시는 그대로 |
| 방문 기록 | `POST /plans/{planId}/visits { items: [{ id, placeId, visited }] }` | 200 `PlanDto`, 상태 `DONE` |
| 동선 추천 (#395) | `GET /plans/{planId}/route-suggestion` | 200 `{ itemIds, currentMinutes, suggestedMinutes, improved, estimated, walkingLimited }`. 일정은 바꾸지 않음 |
| 동선 구간 (#405) | `GET /plans/{planId}/route-legs?itemIds=1,2,3` | 200 `{ legs: [{ fromItemId, toItemId, minutes, meters, estimated, path: [{ lat, lng }] }], totalMinutes, estimated }`. DB는 바꾸지 않음 |

- `PlanDto` = `{ id, title, date(YYYY-MM-DD), region(없으면 ""), memo(없으면 null), status, items: [{ id, place: PlaceDto, fixedTime(HH:mm | null), visited }], routeLegs: [{ fromItemId, toItemId, minutes, meters, path: [{ lat, lng }] }] }`. 항목 `id`는 DB id 문자열입니다. 일정 공개 id(`{planId}`) 아래에서만 쓰고 서버가 일정 주인을 확인하므로 `public_id`를 따로 두지 않습니다(댓글 id와 같은 판단).
- **방문 기록은 처음 기록할 때와 다녀온 일정을 고칠 때 모두 씁니다.** 기록한 뒤의 장소 목록을 순서대로 보내므로 실제로 다닌 순서로 옮길 수 있습니다. `id`가 있는 줄은 그 항목을 남기고 `visited`로 다녀왔는지를 바꾸며(`false`면 '안 간 곳'으로 남음, 자동으로 빼지 않음), 목록에 없는 기존 항목은 일정에서 빠집니다. `id`가 없는 줄은 일정에 없었지만 들른 곳이고 다녀온 곳으로 넣습니다.
- 다녀온 일정(`DONE`)의 장소 목록 · 상태 · 날짜는 `PUT`으로 바꿀 수 없습니다(409 `PLAN_DONE`, 다녀온 날은 기록이므로). 제목은 바꿀 수 있습니다. 순서 · 다녀온 곳은 방문 기록으로 고칩니다.
- **내 지도 '방문 완료':** 방문 기록으로 처음 다녀온 곳이 된 장소가 내 지도에 저장돼 있으면 `VISITED`로 바꿉니다. 저장하지 않은 장소는 저장하지 않습니다(화면이 "저장할까요?"를 묻고 `POST /saved-places`로 먼저 저장). 기록에서 빼거나 체크를 풀어도 내 지도의 방문 표시는 되돌리지 않습니다(내 지도에서 직접 취소).
- 넣을 수 있는 장소는 삭제되지 않았고 공개이거나 내가 만든 장소입니다(게시물의 장소 태그와 같은 `PlaceLinkUseCase`). 넣은 뒤 삭제되거나 비공개가 된 남의 장소는 응답에서 빠집니다. 이런 보이지 않는 항목은 고칠 때(장소 목록 저장 · 상태 바꾸기 · 방문 기록) 서버가 먼저 빼므로, 계획 완료의 빈 일정 확인 · 30곳 제한에 잡히지 않고 저장하면 함께 지워집니다.
- 오류: 400 `PLAN_TITLE_REQUIRED` · `PLAN_TITLE_TOO_LONG`(40자) · `INVALID_PLAN_DATE` · `PLAN_REGION_TOO_LONG`(30자) · `PLAN_MEMO_TOO_LONG`(100자) · `PLAN_PLACE_REQUIRED` · `DUPLICATE_PLAN_PLACE` · `TOO_MANY_PLAN_ITEMS`(30곳) · `INVALID_FIXED_TIME` · `INVALID_PLAN_STATUS` · `EMPTY_PLAN`(장소 없이 계획 완료, 방문 기록에서 모두 뺌) · `PLAN_ITEM_NOT_FOUND`(이 일정의 항목이 아니거나 장소가 맞지 않는 id), 404 `PLAN_NOT_FOUND` · `PLACE_NOT_FOUND`, 409 `PLAN_DONE`.
- **동선 추천 (#395):** 지금 1번 장소에서 출발해 이동 시간 합이 가장 짧은 순서를 돌려줍니다. 1번 장소는 옮기지 않고, 고정 시간이 있는 장소끼리는 시간 순서를 지킵니다(같은 시간이면 지금 순서). **1번 장소의 고정 시간은 따지지 않습니다**(옮기지 않으므로). 돌아오는 길은 세지 않습니다.
  - `itemIds`는 추천 순서의 항목 id(`PlanDto.items[].id`)입니다. 화면에서 보이지 않는 항목은 조회와 같이 빠집니다.
  - `improved`는 추천 순서가 지금 순서보다 나을 때 `true`입니다: 이동이 짧아지거나, **지금 순서가 고정 시간 순서를 어겼을 때 바로잡는** 경우입니다. 뒤의 경우 `suggestedMinutes`가 `currentMinutes`보다 클 수 있습니다. `false`면 지금 순서 그대로이고 두 값이 같습니다.
  - **이동 시간 (#405):** 직선거리 × 1.3이 2km 이하인 장소 쌍은 **카카오맵 도보 경로 조회**(카카오디벨로퍼스 `GET /v2/routing/walk`)의 실제 걷는 시간이고, 그보다 멀면 대중교통을 가정한 직선거리 어림값(12분 + 분당 333m)입니다. 걷는 시간은 오가는 방향이 같다고 봅니다. 키가 없거나 · 길을 못 찾거나 · 호출이 실패하거나 · 한 번 계산의 호출 상한(기본 60)을 넘은 쌍도 어림값(2km까지는 분당 75m, 최소 3분)이고, 이런 구간이 하나라도 있으면 `estimated: true`입니다. 일정 화면의 "이동 약 N분"은 지금처럼 직선 어림이라 동선 추천의 시간과 다를 수 있습니다.
  - **회원별 하루 제한 (#416):** 카카오를 새로 불러야 하는(캐시에 없는) 쌍이 있는 동선 추천만 하루(한국 시간)에 **5번**까지 셉니다. 캐시만으로 끝나거나 카카오 호출이 모두 실패하면(장애 · 시간 초과) 세지 않습니다. 다 쓰면 막지 않고, 새로 구해야 하는 쌍은 어림값으로 채운 뒤 `walkingLimited: true`를 돌려줍니다. 동시에 요청해도 5번을 넘지 않습니다.
  - 장소가 많아 한 번 계산의 호출 상한(60쌍, 약 12곳)을 넘는 일정은 뒤쪽 쌍이 어림값이라, 실제 시간과 어림값이 섞인 표로 순서를 정합니다(`estimated: true`).
  - 받아들이면 화면이 그 순서로 `PUT /plans/{planId} { items }`를 보냅니다. 오류는 404 `PLAN_NOT_FOUND`뿐입니다.
- **저장한 도보 구간 (#418):** 장소 목록을 저장할 때(`PUT /plans/{planId} { items }`) 새 순서의 이어지는 쌍 중 서버 캐시에 실제 도보로 받아 둔 것을 일정에 남깁니다(카카오를 새로 부르지 않음). 더는 이어지지 않거나 만료된 구간은 지우고, 캐시에 없는 쌍의 기존 구간은 그대로 둡니다. 기한은 **7일**이고(카카오 운영정책: 최신으로 유지), 지나면 그 쌍은 직선 어림으로 돌아갑니다. 동선 추천을 다시 받아(하루 5번에 포함) 저장하면 새로 남습니다.
  - `PlanDto.routeLegs`는 그중 지금 순서에서 이어지고 만료되지 않은 구간을 그 순서 방향으로 줍니다. 일정 화면은 이것으로 실제 걷는 길과 "걸어서 N분"을 보여 주고, 없는 쌍은 직선 어림입니다. 동선 구간 API도 서버 캐시가 비었으면(재시작 등) 저장된 구간을 씁니다.
- **동선 구간 (#405):** `itemIds`(항목 id를 다닐 순서대로, 쉼표로 구분)의 이어지는 구간들입니다. 동선 추천 시트가 지금 순서 · 추천 순서 · 손으로 고친 순서의 시간과 지도 경로선을 그릴 때 씁니다. 이동 시간 규칙은 동선 추천과 같고, `path`는 실제 걷는 길 좌표(어림 구간은 출발 · 도착 두 점)입니다. `totalMinutes`는 구간 시간의 합입니다. **카카오를 부르지 않고** 캐시 · 어림값만 씁니다(동선 추천이 먼저 표를 캐시에 채움). 그래서 하루 제한을 세지 않고, 제한을 우회하는 데 쓸 수 없습니다.
  - 일정의 보이는 항목을 빠짐없이 한 번씩 보내야 합니다. 빠졌거나 · 겹치거나 · 이 일정의 항목이 아니면 400 `PLAN_ITEM_NOT_FOUND`, 남의 · 없는 일정은 404 `PLAN_NOT_FOUND`입니다.
  - 길찾기 결과는 서버 메모리에 찾은 길은 하루, 길이 없다는 답은 1시간 캐시합니다(카카오 운영정책: 사용자 경험 개선 목적의 캐시만, 최신으로 유지). 하루 무료 1,000건이고 넘으면 건당 10원이라, 무료 쿼터를 다 쓰면 그날(한국 시간)이 끝날 때까지 어림값만 씁니다.
- 만들지 않은 것: 예약(`plan_item_reservations`) · 일정 공유(`plan_shares`) · 동행자 · 복사 출처, 외부 길찾기 이동 시간 · 날씨(2차 · 보류).

### 5.20 통합 검색과 장소 검색 (#364)

검색엔진 없이 PostgreSQL(`pg_trgm` + 자모 분해)로 구현합니다. 검색 쿼리는 모듈마다 out-port 뒤에 두어, 나중에 검색엔진을 도입하면 어댑터만 바꿉니다. 설계 근거는 #364, 계약 결정은 #365에 있습니다.

**통합 검색: `GET /api/v1/search?q=&type=`**

| 항목 | 규칙 |
| --- | --- |
| 대상 | `type` = `user` · `post` · `collection`. **장소는 통합 검색에서 찾지 않습니다**(아래 지도 장소 검색) |
| 쓰는 곳 | 홈 통합 검색(`/search`), DM 대화 상대 찾기(`type=user`) |
| 접근 | 로그인 필수(비로그인 401) |
| 검색어 | 앞뒤 공백을 지웁니다. 비면 빈 목록입니다. `type=user`는 맨 앞의 `@` 하나를 떼고 찾습니다(프론트도 떼고 보냄) |
| 개수 | 대상마다 최대 50개, 페이지 없음 |
| 응답 | `{ "type": "user", "items": [...] }`. `items`는 대상별 기존 응답 모양입니다: 사용자 = 프로필과 같은 `UserDto`(`isFollowing` 포함), 게시물 = 피드 목록과 같은 `PostDto`, 컬렉션 = 프로필 컬렉션 탭과 같은 `CollectionDto` |
| 오류 | `type`이 없거나 세 값이 아니면(`place` 포함) 400 `INVALID_INPUT` |

| 대상 | 찾는 곳 | 기능 | 정렬 | 보이는 조건 |
| --- | --- | --- | --- | --- |
| `user` | 아이디(`username`)만. 이름 · 닉네임은 찾지 않습니다(화면에 보이는 이름이 아이디, 6장 "회원의 아이디와 이름") | 자동완성(대소문자 무시) | 완전 일치 > 앞부분 일치 > 포함, 같으면 아이디 오름차순 | 프로필(`/users/{username}`)과 같은 기준: ACTIVE 회원만, 차단 사이(양방향) 제외 |
| `post` | 본문(나눠 쓴 텍스트 항목 · 사진 한마디 포함) · 게시물에 올라간 장소 이름. 작성자 이름은 찾지 않습니다(사람은 `type=user`) | 키워드 포함(대소문자 무시). 장소 이름은 띄어쓰기도 무시(`맥도날드 강남` → `한국맥도날드강남2호점`) | 최신순(작성 시각, 공개 id 내림차순) | 피드 목록과 같은 기준(내 글 전부, 남의 PUBLIC, 팔로우한 사람의 FOLLOWERS, 삭제 · 숨김 · 차단 사이 제외) |
| `collection` | 제목 | 오타 · 자동완성 · 초성(`ㅅㅅㅋㅍ` → `성수 카페`, #410). 띄어쓰기는 무시합니다(`성수카페` = `성수 카페`). 입력 도중 받침이 붙은 검색어(`성숰`)도 찾습니다(지도 장소 검색과 같은 한글 규칙) | 완전 일치 > 앞부분 일치 > 포함 > 유사도. 초성 · 받침을 옮긴 값으로 제목 전체가 같아도 완전 일치입니다(`ㅅㅅㅋㅍ` = `성수 카페`). 같은 단계 안에서는 원래 검색어 일치가 받침을 옮긴 값으로만 일치한 것보다 먼저이고, 그다음 최신순 | 프로필 컬렉션 탭과 같은 기준(관계에 따른 공개 범위, 차단 사이 · 삭제 · 관리자 숨김 제외, 소유자 ACTIVE) + **탐색 비노출(`isListed: false`) 제외**(본인 것도 검색에는 나오지 않음) |

- 오타 · 자동완성은 자모 분해 값(`normalize(…, NFKD)`)에 `pg_trgm`을 씁니다. 검색어도 같은 방식으로 정규화합니다. 오타는 제목 전체가 아니라 제목 안에서 가장 비슷한 부분과 비교합니다(`word_similarity`, 장소 검색과 같음). 기준값은 `pg_trgm` 기본값 0.6입니다(#370에서 유지). 검색어가 짧으면 한 글자 오타도 0.6에 못 미칠 수 있습니다(`골묵 기록` → `골목 기록`은 0.44).
- 게시물 의미검색은 게시물 데이터가 쌓일 때까지 보류합니다(#373).

**지도 장소 검색: `GET /api/v1/places/search?q=&lat=&lng=&address=&bbox=` (유스케이스 #366, HTTP #430, 복합건물 범위 #264)**

통합 검색에서는 빠지지만, 지도 검색 · 복합건물 안 검색(#262) · 장소 직접 추가 · DM 장소 첨부 · 일정 장소 고르기가 같은 장소 검색 로직을 씁니다. 로직은 #366, HTTP 연결은 #430이고, 복합건물 범위 조건(`address` · `bbox`)은 #264에서 붙였습니다.

| 항목 | 규칙 |
| --- | --- |
| 접근 | 로그인 필수(비로그인 401) |
| 파라미터 | `q` 검색어(앞뒤 공백 제거, 없거나 비면 빈 목록). **한글 자음 한 글자뿐이면(`ㅂ`, 쌍자음 `ㅆ` 포함) 검색하지 않고 200 빈 목록입니다(#432).** 입력기가 `ㅂ` → `부` → `북`을 거치는 사이에 나가는 검색어로, 거의 모든 장소에 걸리고 인덱스도 못 써 표를 훑기 때문입니다. 겹자음 한 글자(`ㅄ`, 풀면 자음 두 개) · 한 음절(`성`) · 영문 · 숫자 한 글자는 검색합니다. 프론트도 같은 규칙이면 요청을 보내지 않고 "조금 더 입력해 주세요"를 보여 줍니다. `lat` · `lng` 지도 중심(선택, 둘 다 있을 때만 거리 정렬에 씀). 지도 탭 검색만 보내고, 장소 고르기 화면들은 보내지 않습니다. `address` · `bbox` 복합건물 범위(선택, 함께 보냄, 아래 "복합건물 안 검색") |
| 응답 | 장소 배열 `[PlaceDto]`(`id` 공개 id, `name`, `address`, `region`, `lat`, `lng`, `category`, `isCustom`(출처가 `CUSTOM`), `visibility`, `description`, `imageUrl`, `businessHours`는 늘 `null`) |
| 오류 | `lat` · `lng` 중 하나만 있거나, 숫자가 아니거나(NaN · Infinity 포함), 범위(위도 ±90 · 경도 ±180)를 벗어나면 400 `INVALID_INPUT`. `address` · `bbox` 중 하나만 있거나(공백뿐인 `address`는 없는 것으로 봄), `bbox`가 `서,남,동,북` 숫자 네 개가 아니거나 서 > 동 · 남 > 북 · 좌표 범위 밖이거나 한 변이 16km를 넘거나, `lat` · `lng`와 함께 오면 400 `INVALID_INPUT` |
| 찾는 곳 | 장소 이름 |
| 기능 | 오타 · 자동완성 · 초성(`ㅅㅌㅂㅅ`, 초성만 뽑은 값과 비교. 검색어에 한글 초성이 하나 이상 있을 때만, 영문 · 숫자와 섞어도 됨). 띄어쓰기는 무시합니다(`맥도날드 강남` = `맥도날드강남`). 오타는 이름 전체가 아니라 이름 안에서 가장 비슷한 부분과 비교합니다(`스타벗스` → `스타벅스강남점`). 기준은 `word_similarity` 0.6(`pg_trgm` 기본값, #370에서 유지) |
| 개수 | 최대 20곳(#521). #432에서 8곳으로 줄였다가, 지점이 많은 이름은 원하는 지점이 8곳 안에 들지 않아 되돌렸습니다. 찾은 장소를 모두 정렬한 뒤 자르므로 DB 비용은 개수와 거의 관계없습니다. 지도 검색 · 장소 직접 추가 · DM 장소 첨부 · 일정 장소 고르기 · 링크 가져오기 위치 바로잡기가 모두 20곳입니다 |
| 역(`STATION`) | 검색어에 "역"이 들어 있을 때만 넣습니다 |
| 정렬 | 완전 일치 > 앞부분 일치 > 포함 > 유사도. 초성 · 받침을 옮긴 값으로 이름 전체가 같아도 완전 일치입니다(`ㅅㅌㅂㅅ` = `스타벅스`, #429). 같은 단계 안에서는 원래 검색어 일치가 입력 도중 받침을 옮긴 값(`블룹` → `블루ㅂ`)으로만 일치한 곳보다 먼저입니다. **지도 중심 좌표(`lat` · `lng`)를 받으면 가까운 곳이 먼저입니다(#521):** 거리를 1km 단위로 묶어 일치 단계보다 먼저 보고, 같은 묶음 안에서 완전 일치 > 앞부분 > 포함 > 거리 순입니다. 이름 일치 단계를 먼저 보면 멀리 있는 앞부분 일치(`국밥`→ 141km `국밥…대전점`)가 바로 옆 포함 일치(0km `육전국밥홍대점`)보다 앞에 오기 때문입니다. 오타로만 걸린 곳과 받침을 옮긴 값으로만 걸린 곳은 가까워도 그 뒤입니다. 좌표를 보내지 않는 장소 고르기 화면은 일치 단계 순 그대로입니다 |
| 보이는 조건 | 삭제되지 않은 공개 장소 + 보는 회원이 만든 비공개 장소(장소 상세와 같은 기준) |

**복합건물 안 검색 (#264):** 프론트는 지도에 불러온 장소 중 주소가 같고 서로 10m 이내로 이어지는 장소를 복합건물 하나로 묶습니다(`frontend` `complexBuildings.ts`, `place_category_mapping.md` 10.7). 롯데타워처럼 가게가 수백 곳이면 목록에서 찾기 어려워, 그 건물 안에서만 찾게 합니다(#262). **검색 대상은 사용자가 지도에서 본 건물, 곧 시트 목록의 장소입니다.** 시트 목록과 검색 결과는 늘 같은 장소 집합에서 나와야 합니다.

| 항목 | 규칙 |
| --- | --- |
| 파라미터 | `address` 건물 주소, `bbox` 시트 장소들의 좌표를 꼭 맞게 감싼 영역(`서,남,동,북`, `/places`와 같은 형식, 넓히지 않음). 함께 보냅니다 |
| 범위 | 주소가 같고(앞뒤 공백 무시) `bbox` 안(경계 포함)의 장소. 서버는 영역을 넓히지 않습니다. 넓히면 시트에 없는 장소가 섞이고, 최대 20곳 안에서 시트의 장소를 밀어냅니다. 영역 밖이면 가까워도, 영역 안이어도 주소가 다르거나 없으면 뺍니다 |
| 프론트 처리 | 받은 결과 중 시트 목록에 있는 장소(id)만 남깁니다. 지도 조회가 잘려(아래) 건물 일부만 불러온 경우에도 시트에 없는 장소는 보이지 않게 하기 위해서입니다 |
| 그 밖 | 검색어 · 기능 · 개수 · 역 · 정렬 · 보이는 조건은 위 표와 같습니다. 지도 중심(`lat` · `lng`)은 함께 받지 않아 거리로 정렬하지 않습니다 |
| 프론트 · mock | 아직 연결하지 않았습니다. 지금 복합건물 시트(#263)는 시트 목록을 브라우저에서 이름 · 카테고리 포함 검색으로 거릅니다. 서버 검색을 붙이면 초성 · 오타 검색이 더해집니다. 연결할 때 mock(`/places/search`)도 같은 범위 규칙으로 맞춥니다 |

- 알려진 한계: 줌 17 이상의 SYSTEM 장소는 화면당 최대 500곳을 이름순으로 잘라 받습니다(`PlaceQueryService.MAX_LIST`). 가게가 아주 많은 곳에서는 건물의 장소 일부가 지도에 없을 수 있고, 그때 건물 핀 · 시트에는 불러온 장소만 보입니다. 지도 조회의 문제라 검색에서 메우지 않고 따로 다룹니다.

- 링크 가져오기의 장소 매칭(`PlaceSearchUseCase.searchByName`, 5.18)과는 **별개 유스케이스**입니다. 규칙(개수 · 오타 · 초성 · 거리)이 다르고, 링크 가져오기는 진행 중인 작업이라 그 유스케이스를 바꾸지 않습니다.

**mock:** 테스트용으로 위 규칙에 맞춥니다(#372, 규칙은 `frontend/mocks/lib/search.ts`). `/search`는 `user` · `post` · `collection`만 최대 50개이고, `type`이 없거나 세 값이 아니면(`place` 포함) 400 `INVALID_INPUT`입니다. 찾는 곳 · 정렬 · 보이는 조건은 위 표와 같습니다(사용자는 아이디만, 게시물은 본문 · 텍스트 항목 · 사진 한마디 · 장소 이름, 컬렉션은 제목만 + 탐색 비노출 제외). `/places/search`는 최대 20곳 · 자음 한 글자 빈 목록(#432) · 지도 중심이 있으면 1km 묶음 거리 정렬(#521, 동네 · 주소로만 찾은 곳은 뒤)과 역 규칙입니다(규칙은 `frontend/mocks/lib/placeSearch.ts`). **오타 · 초성 검색은 흉내 내지 않고** 포함 검색만 하므로, 오타 · 초성 결과는 실제 백엔드에서 확인합니다.

**프론트 연결(#372):** `/search`는 `BACKEND_PATHS`에 있어 `BACKEND_URL`을 정하면 홈 검색과 DM 대화 상대 찾기가 실제 백엔드로 갑니다. 프론트는 대상마다 엔티티의 `search`(`userApi` · `postApi` · `collectionApi`)를 부르고, 응답 항목을 바로 도메인 모델로 바꿉니다(결과마다 상세를 다시 부르지 않음).

### 5.21 푸시 알림 · 기기 등록 (#383)

앱을 열어 두지 않아도 앱 안 알림(5.16)과 메시지를 푸시로 받습니다. 발송은 **FCM**(Firebase Cloud Messaging)입니다. 웹 · iOS · Android 앱이 같은 토큰 형식과 발송 경로를 쓰므로, 나중에 앱이 생겨도 앱이 토큰을 등록하기만 하면 됩니다. 웹은 Firebase JS SDK와 서비스 워커로 토큰을 받고, iOS 웹은 홈 화면에 추가한 PWA(iOS 16.4 이상)에서만 받을 수 있습니다. 모두 로그인이 필요하고 쓰기는 CSRF 헤더가 필요합니다.

| 할 일 | 요청 | 응답 |
| --- | --- | --- |
| 내 기기 목록 | `GET /me/devices` | 200 `DeviceDto[]`, 마지막 사용 최근 순 |
| 등록 · 갱신 | `POST /me/devices { token, platform, name }` | 200 `DeviceDto` |
| 기기별 켬/끔 | `PATCH /me/devices/{deviceId} { pushEnabled }` | 200 `DeviceDto` |
| 등록 해제 | `DELETE /me/devices/{deviceId}` | 204 |

- `DeviceDto` = `{ id, name, platform, pushEnabled, lastActiveAt, createdAt }`. `id`는 DB id 문자열, `platform`은 `WEB` · `IOS` · `ANDROID`입니다. 토큰은 응답에 넣지 않습니다.
- **등록은 토큰 기준으로 한 행입니다.** 같은 토큰이 내 기기로 있으면 이름 · 마지막 사용 시각만 바꾸고 기기별 푸시 값은 그대로 둡니다. 다른 회원의 기기로 있으면 그 행을 나에게 옮기고 기기별 푸시를 켭니다(같은 브라우저에서 다른 계정으로 로그인). 처음 등록하면 기기별 푸시가 켜집니다. 토큰은 바뀔 수 있어서 프론트는 앱을 열 때마다(권한이 있으면) 다시 등록합니다.
- 한 회원은 10대까지 등록합니다. 넘으면 가장 오래 쓰지 않은 기기를 지웁니다.
- `name`은 프론트가 만든 기기 이름(예: `Chrome · macOS`)입니다. 앞뒤 공백을 지우고 50자까지 자르며, 비어 있으면 플랫폼 이름(`웹 브라우저` · `iOS 앱` · `Android 앱`)을 씁니다.
- **'이 기기' 표시는 프론트가 합니다.** 서버는 어느 기기가 요청했는지 모르므로, 프론트가 등록 응답의 `id`를 이 브라우저에 기억해 목록과 비교합니다.
- **로그아웃:** 프론트가 로그아웃하기 전에 이 기기를 등록 해제합니다. 실패해도 로그아웃은 계속합니다.
- **오래 쓰지 않은 기기:** 마지막 사용(`lastActiveAt`)이 15일보다 오래된 기기는 서버가 매일 지웁니다. 로그인이 저절로 풀린 브라우저(7일, 로그아웃 때의 해제를 거치지 않음)에 이전 계정의 푸시가 가지 않게 하려는 것입니다. 그래서 프론트는 회원 화면 어디서 열든(푸시를 눌러 바로 여는 대화방 · 게시물 포함) 앱을 열 때와, 켜 둔 탭으로 돌아오거나 창에 다시 포커스가 올 때(하루에 한 번) 다시 등록해 마지막 사용을 갱신합니다.
  - 정리된 기기가 다시 등록되면 새 기기처럼 기기별 푸시가 켜진 상태입니다(다른 기기 목록에서 꺼 둔 값은 남지 않음). 15일 넘게 쓰지 않다가 다시 쓰기 시작한 기기라 의도한 동작입니다. 이 브라우저에서 목록에서 뺀 경우는 브라우저가 기억해(`pickong.pushOptedOut`) 자동으로 다시 등록하지 않습니다.
- 오류: 400 `INVALID_DEVICE_TOKEN`(빠짐 · 빈 값 · 1,024자 초과) · `INVALID_DEVICE_PLATFORM` · `INVALID_INPUT`(`pushEnabled`가 true · false가 아님), 404 `DEVICE_NOT_FOUND`(내 기기가 아님).

**보내는 조건 (모두 맞아야 보냄)**

1. 받는 사람이 정상(ACTIVE) 회원입니다. 탈퇴 유예 · 정지 중에는 보내지 않고, 익명화할 때 기기를 지웁니다.
2. 알림 설정(`/me/notification-settings`)의 `pushEnabled`와 그 종류의 항목이 켜져 있습니다. 좋아요 = `FEED_LIKE` · `COMMENT_LIKE`, 댓글 = `COMMENT` · `COMMENT_REPLY`, 새 팔로워 = `FOLLOW`, 메시지 = 새 메시지, 일정 알림 = `PLAN_REMINDER`(#479)입니다.
3. 기기별 `pushEnabled`가 켜진 기기에만 보냅니다.
4. 앱 안 알림은 **새로 저장된 알림만** 보냅니다. 같은 사람이 다시 좋아요 · 다시 팔로우해서 하나로 합쳐지면 보내지 않습니다. 또한 알림 목록에 보일 알림(5.16의 '보이는 알림')만 보냅니다.
5. 메시지는 새 메시지가 전달되는 참여자(차단으로 숨긴 사람 제외)에게 보내고, 그 대화방의 알림을 끈(`muted`) 사람에게는 보내지 않습니다. 그룹 안내 메시지(만들기 · 초대 · 나가기 등)는 보내지 않습니다.

**내용** — 문구는 서버가 만듭니다(앱 안 알림 목록의 문구와 같음). 메시지는 `notification { title, body }` + `data { type, link }`이고, 웹은 누르면 `link`를 엽니다.

| `type` | 제목 | 본문 | `link` |
| --- | --- | --- | --- |
| `FOLLOW` | 찜콩 | `{아이디}님이 회원님을 팔로우했어요.` | `/users/{아이디}` |
| `FEED_LIKE` | 찜콩 | `{아이디}님이 회원님의 게시물을 좋아해요.` | `/posts/{postId}` |
| `COMMENT` | 찜콩 | `{아이디}님이 회원님의 게시물에 댓글을 남겼어요: {댓글 첫 줄}` | `/posts/{postId}?comment={commentId}` |
| `COMMENT_REPLY` | 찜콩 | `{아이디}님이 회원님의 댓글에 답글을 남겼어요: {답글 첫 줄}` | 위와 같음 |
| `COMMENT_LIKE` | 찜콩 | `{아이디}님이 회원님의 댓글을 좋아해요: {내 댓글 첫 줄}` | 위와 같음 |
| `PLAN_REMINDER` | 찜콩 | `내일 “{일정 제목}” 일정이 있어요.` (당일 알림이면 `오늘 …`) | `/plans/{planId}` |
| `MESSAGE` (1:1) | `{보낸 사람 아이디}` | 본문 첫 줄. 첨부만 있으면 `사진을 보냈어요.` · `장소를 공유했어요.` · `게시물을 공유했어요.` | `/messages/{conversationId}` |
| `MESSAGE` (그룹) | `{그룹 이름}` | `{보낸 사람 아이디}: {1:1과 같은 본문}` | 위와 같음 |

- 댓글 · 메시지 본문은 첫 줄을 100자까지 자릅니다. 웹에서는 같은 대화방의 메시지 알림이 하나로 겹칩니다(최신 것만 보임).
- 앱이 앞에 떠 있으면 프론트는 푸시를 띄우지 않습니다. 종 아이콘(5.16)과 대화 목록(5.9)이 실시간으로 바뀌기 때문입니다.
- **발송은 커밋 뒤 비동기**로 합니다. 실패해도 원래 작업과 앱 안 알림은 그대로이고, 다시 보내지 않습니다. FCM이 무효 토큰이라고 답하면(`UNREGISTERED` 등) 그 기기를 지웁니다.
- 서버에 Firebase 키가 없으면(로컬 · 테스트) 보내지 않고 로그만 남깁니다. 기기 등록 API는 그대로 동작합니다.
- 만들지 않은 것: 마케팅 푸시, 방해 금지 시간, 다른 기기 로그아웃(로그인 세션 관리는 별도 기능).

### 5.22 유료 컬렉션 판매와 결제 및 구매

판매 자격·가격·미리보기와 스냅샷 저장(#352)에 이어 컬렉션·구매(#415 · #425)와 토스 결제(#440)를 연결합니다. 아래 경로 앞에는 `/api/v1`이 붙습니다.

| 메서드 | 경로 | 이번 범위 |
| --- | --- | --- |
| GET · POST | `/collections` | 내 목록 · 생성. 로그인 필요. 목록은 내가 정한 순서이고, 새 컬렉션은 맨 아래 (#584) |
| PUT | `/collections/reorder` | 내 컬렉션 순서 변경 (#584). 본문 `{"collectionIds":[...]}`, 200 새 순서의 내 목록(`CollectionDto[]`). 보낸 것을 앞에 두고 보내지 않은 것은 기존 순서로 뒤에. 내 것이 아닌 · 형식이 틀린 id · 중복은 건너뜀. 빈 목록 400 `NO_COLLECTION_SELECTED` |
| GET · PUT · DELETE | `/collections/{collectionId}` | 상세는 비로그인 PUBLIC 허용. 수정·삭제·판매 상태·가격은 소유자 |
| POST | `/collections/{collectionId}/items` | 저장 장소에서 담기. 기존 계약 유지 |
| PUT | `/collections/{collectionId}/items/reorder` | 순서 변경. 기존 계약 유지 |
| PUT | `/collections/{collectionId}/rating` | 유료 컬렉션 별점. 로그인 · CSRF. 본문 `{score}`는 1~5 정수 |
| GET | `/users/{username}/collections` | 프로필 카드. 로그인 필요. 주인이 정한 순서 (#584) |
| GET | `/me/creator` | 기존 크리에이터 상태. 프론트는 `APPROVED`일 때만 유료 가격·판매 조작 |

**가격**

- 최소 500원, 최대 50,000원, 100원 단위, 정수만.
- POST: `price` 누락 또는 null은 무료, 유효 정수는 유료.
- PUT: `price` 누락은 기존 가격 유지, `price=null`은 무료 전환, 유효 정수는 설정·변경.

**판매 상태**

- 응답 `saleStatus`: `FREE` · `PAUSED` · `ON_SALE`.
- 요청 `saleStatus`: `PAUSED` · `ON_SALE`만. 생략하면 유지.
- 유료 생성 직후 `PAUSED`. 유료 컬렉션은 `PUBLIC`.
- 판매 시작·재개에는 활동 중 승인 크리에이터와 공개 적격 장소 3곳 이상이 필요합니다. 공개 적격은 삭제되지 않고 좌표가 비어 있지 않은 `PUBLIC` 장소입니다. 빈 좌표(`POINT EMPTY`)는 DB가 새로 저장하지 못하게 막고, 예전에 저장된 행은 미리보기·판매 장소 수·스냅샷에서 뺍니다(#352).
- 판매 중지는 가격을 유지합니다. 조건이 깨지면 판매가 멈추고, 조건이 복구돼도 자동으로 재개하지 않습니다.
- `isListed`는 판매 상태와 별개입니다.

**상세 권한**

- 카드: `isMine`, `isPurchased`, `isLocked`, `price`, `saleStatus`, `ratingAverage`, `ratingCount`, `salesCount`. 현재 목록·프로필 카드의 `isPurchased`는 false 고정이며, 활성 구매 판정은 상세에 반영합니다. `ratingAverage`는 별점이 없으면 null이고 있으면 소수 한 자리입니다. `ratingCount`는 별점을 남긴 사람 수, `salesCount`는 상태가 `ACTIVE`인 구매 수입니다. 평균과 판매 수는 저장 카운터가 아니라 그 자리에서 셉니다. 무료 컬렉션도 필드는 오지만 화면은 별점·판매 수를 보여 주지 않습니다.
- 상세 추가: `canPurchase`, `places`, `lockedPlaceCount`, nullable `coverImageUrl`, `myRating`. `myRating`은 요청자가 환불되지 않은 구매를 유지하고 별점을 남겼을 때만 1~5이고, 아니면 null입니다.
- 소유자는 기존과 같이 볼 수 있는 장소를 모두 받습니다.
- 유료 비소유자는 공개 적격 장소 최대 2곳만 받습니다. 잠긴 장소는 `lockedPlaceCount`만 있고 UUID·이름·주소·좌표·사진·지도 마커를 넣지 않습니다.
- 표지는 그 미리보기 장소의 사진이거나 null입니다.
- 상세의 `isPurchased`와 nullable `purchaseId`는 요청자의 활성 구매를 나타냅니다. 컬렉션 상세의 공개·미리보기 규칙은 그대로 적용되고, 구매 시점의 내용은 별도 구매 스냅샷으로 열람합니다.
- `canPurchase`는 현재 로그인 사용자의 구매 가능 여부입니다. 활동 중인 비소유자, 활성 구매 없음, 관리자 숨김이 아닌 `PUBLIC`·`ON_SALE` 컬렉션과 유효 가격, 활동 중인 승인 판매자와 등급 수수료율이 필요합니다. `saleStatus`는 컬렉션의 판매 상태입니다.

**별점**

- `PUT /collections/{collectionId}/rating` 본문은 `{score}`입니다. 1~5 정수만 받고 `4.0`은 허용하며 `4.5`는 400 `INVALID_RATING`입니다.
- 그 컬렉션의 환불되지 않은 구매(`ACTIVE`)를 유지한 회원만 남깁니다. 없으면 403 `RATING_REQUIRES_PURCHASE`, 무료 컬렉션은 400 `RATING_PAID_ONLY`입니다. 소유자는 구매할 수 없으므로 별점도 남기지 못합니다.
- 컬렉션당 회원 하나이고 다시 보내면 점수를 바꿉니다. 별도 삭제 API는 없습니다. 환불이 끝나면 그 회원의 별점을 지웁니다.
- 없거나 삭제된 컬렉션, 그리고 숨김인데 구매가 없는 회원은 404 `COLLECTION_NOT_FOUND`입니다.
- 응답은 `{score, ratingAverage, ratingCount, salesCount}`입니다.

**오류**

- 400 `INVALID_COLLECTION_PRICE` · `PAID_COLLECTION_REQUIRES_PUBLIC` · `INVALID_COLLECTION_SALE_STATUS` · `INVALID_RATING` · `RATING_PAID_ONLY`
- 403 `CREATOR_SELLING_NOT_ALLOWED` · `RATING_REQUIRES_PURCHASE`
- 409 `COLLECTION_NOT_READY_FOR_SALE` · `COLLECTION_SALE_CONFLICT`
- 기존 인증·인가·CSRF·404 `COLLECTION_NOT_FOUND`는 유지합니다.
- 결제 준비·승인 중 판매가 중지되면 409 `COLLECTION_NOT_ON_SALE`을 반환할 수 있습니다.

**결제 API (#440)**

준비·승인·내 결제 조회는 회원 인증이 필요하며, 회원 POST는 CSRF를 검증합니다. 공통 인증 오류는 401 `UNAUTHORIZED`이며 CSRF 실패는 403 `INVALID_CSRF_TOKEN`입니다. `PaymentResponse`는 `orderId`, `amount`, `status`, `purpose`, `targetId`, `orderName`, `paymentKey`, `approvedAt`, nullable `purchaseId`를 씁니다. `targetId`는 컬렉션 공개 UUID, `orderName`은 준비 응답에서만 값이 있습니다.

| 메서드 | 경로 | 요청 및 응답 | 주요 오류와 부작용 |
| --- | --- | --- | --- |
| POST | `/payments/prepare` | `{purpose:"COLLECTION", targetId}` → 200 `PaymentResponse`(`READY`) | 판매·구매 자격을 확인하고 서버 가격과 새 주문번호를 저장합니다. 400 `INVALID_INPUT`, 404 `COLLECTION_NOT_FOUND`, 아래 구매 자격 오류 |
| POST | `/payments/confirm` | `{orderId, paymentKey, amount}`. 주문번호·결제 키는 비어 있지 않아야 하며 결제 키는 최대 200자, 금액은 양의 정수 → 200 `PaymentResponse`(`APPROVED`) | 이미 승인된 본인 주문은 기존 결과를 반환합니다. 400 `INVALID_INPUT`, 403 `PAYMENT_OWNER_MISMATCH`, 404 `PAYMENT_NOT_FOUND`, 409 `PAYMENT_AMOUNT_MISMATCH` · `PAYMENT_PRICE_CHANGED` · `PAYMENT_IN_PROGRESS` · `PAYMENT_NOT_READY` · `PAYMENT_FAILED` · `PAYMENT_RESULT_UNKNOWN` · `PAYMENT_COMPENSATION_UNKNOWN` 및 구매 자격 오류 |
| GET | `/me/payments` | 본인 주문의 `PaymentResponse[]` → 200. 생성 시각·ID 내림차순 | 읽기 전용. 승인 건의 구매 참조가 있으면 `purchaseId`를 반환합니다. |
| POST | `/payments/toss/webhook` | 원문 본문, `tosspayments-webhook-transmission-time`, `tosspayments-webhook-signature` → 빈 200 | 회원 세션·CSRF 대신 서명을 검증합니다. 서명·전송 시각 검증 실패는 빈 401, 반영 중 예외는 빈 500. `PAYMENT_STATUS_CHANGED`의 주문번호는 조회 대상을 찾는 데만 쓰고 PG 조회로 상태를 검증합니다. |

구매 자격 오류는 403 `SELF_COLLECTION_PURCHASE` · `BUYER_NOT_ACTIVE` · `CREATOR_SELLING_NOT_ALLOWED`, 404 `COLLECTION_NOT_FOUND`, 409 `CREATOR_FEE_RATE_UNAVAILABLE` · `COLLECTION_NOT_ON_SALE` · `ALREADY_PURCHASED`입니다. 승인 도중 금액이 바뀌면 `COLLECTION_PRICE_MISMATCH`(409)가 발생할 수 있습니다. 구매 버전을 만들 수 없는 장소 좌표는 409 `COLLECTION_SNAPSHOT_LOCATION_INVALID`이며 승인 중 버전 저장이 실패하면 보상 정책을 적용합니다.

가격·주문번호는 서버에서 확정합니다. `READY → APPROVING`을 먼저 커밋하고 PG를 호출합니다. 승인과 구매 권한은 같은 트랜잭션에서 커밋합니다. 승인 거절 또는 보상 전액 취소 확인 시 `FAILED`, 승인 조회나 취소가 불확실하면 `APPROVING`입니다. 이미 `APPROVED`인 건의 전액 취소가 PG에서 확인되면 승인 이력을 유지하고 구매를 `REFUNDED`로 바꿉니다. 연결된 환불과 정산 후속 처리는 아래 계약을 따릅니다. 권한 부여가 실패하면 롤백 후 보상하고, 스케줄러는 주문별 예외를 격리하고 별도 트랜잭션으로 기록과 갱신 시각을 남깁니다. 재시도는 PG 상태를 다시 조회한 뒤 수행하고 승인과 보상 취소는 용도가 다른 PG 멱등 키를 씁니다. 세부 상태는 [backend 5.2.4](backend_blueprint.md#524-결제-승인과-구매-권한-확정-정합성)를 따릅니다.

**구매 API (#425 · #440)**

모두 회원 본인 구매 기준이며 `purchaseId`는 양의 내부 ID 문자열입니다. 잘못된 ID는 400 `INVALID_INPUT`, 없거나 다른 회원의 구매는 404 `PURCHASE_NOT_FOUND`입니다. POST는 CSRF를 검증합니다.

| 메서드 | 경로 | 응답 및 부작용 |
| --- | --- | --- |
| GET | `/me/purchases` | 200 `PurchaseResponse[]`. 본인 구매 내역, 읽기 전용 |
| GET | `/me/purchases/{purchaseId}` | 200 `PurchaseResponse`. 본인 구매 상세, 읽기 전용 |
| GET | `/me/purchases/{purchaseId}/snapshot` | 200 `PurchaseSnapshotResponse`. 미열람은 메타데이터와 장소 수, 열람 후에는 저장된 장소를 반환. 읽기 전용 |
| POST | `/me/purchases/{purchaseId}/snapshot/open` | 요청 본문 없음. 200 `PurchaseSnapshotResponse`. 최초 시각 기록과 콘텐츠 반환, 재호출은 최초 시각 유지 |

`PurchaseResponse`는 `id`, `collectionId`(공개 UUID), `title`, `sellerId`, `amount`, `feeRate`, `feeAmount`, `status`(`ACTIVE`·`REFUNDED`), `firstViewedAt`, `purchasedAt`, `refundInfo`(아래 `PurchaseRefundResponse`)입니다. 승인 직후 `firstViewedAt`은 null입니다. 승인과 구매 상세 조회는 열람을 기록하지 않습니다.

`PurchaseSnapshotResponse`는 `purchaseId`, `versionId`, `versionNo`, `title`, `description`, `firstViewedAt`, `placeCount` 및 열람한 경우의 `places`(`position`, `name`, `address`, `category`, `imageUrl`)입니다. `imageUrl`은 구매 당시 장소 사진이고 항상 키가 있으며 없으면 null입니다. 원본 장소 사진이 바뀌거나 지워져도 그대로입니다. 미열람 GET은 `firstViewedAt: null`을 반환하고 `places`를 생략합니다. 두 스냅샷 경로 모두 환불 대기·처리·결과 확인 중에는 409 `REFUND_BLOCKED`, 환불 완료 구매에는 403 `PURCHASE_SNAPSHOT_CLOSED`, 관리자가 숨긴 컬렉션(`hidden_at`)에는 403 `PURCHASE_SNAPSHOT_HIDDEN`을 반환합니다. 숨김 차단은 환불 검사 뒤에 하며 최초 열람 시각을 기록하지 않습니다. 판매자의 정지·탈퇴, 컬렉션 삭제·비공개·무료 전환 뒤에도 구매자는 계속 열람합니다(#352). 본인 구매 확인과 최초 열람의 잠금·롤백 규칙은 [backend 5.2.5](backend_blueprint.md#525-버전-스냅샷--첫-열람--환불)를 따릅니다.

결제 준비와 권한 부여 시 판매 자격을 각각 검사합니다. 구매 시점의 버전, 판매자, 금액, 수수료율과 수수료액을 저장합니다. 수수료액은 구매액 × 수수료율을 원 단위 HALF_UP으로 계산하며, 이후 가격·등급·수수료율 변경과 무관하게 저장값을 사용합니다.

**판매 버전 API (#290 · #291)**

소유자가 "어떤 내용으로 팔렸는지" 보는 읽기 전용 API입니다. 로그인 필수이고 **소유자 전용**입니다. 구매자는 위 스냅샷 API로 자기가 산 버전만 봅니다. 버전은 구매가 승인될 때 내용이 바뀌었으면 하나씩 생기므로(backend 5.2.5) 판매된 적 없는 컬렉션은 빈 배열입니다. 지금 무료로 바꿨거나 관리자가 숨긴 컬렉션도 소유자는 예전 버전을 봅니다.

| 메서드 | 경로 | 응답 |
| --- | --- | --- |
| GET | `/collections/{collectionId}/versions` | 200 `CollectionVersionResponse[]`. 최신 버전(번호 큰 것)부터, 페이지 없음 |
| GET | `/collections/{collectionId}/versions/{versionNo}` | 200 `CollectionVersionDetailResponse` |

- `CollectionVersionResponse`는 `versionNo`, `title`, `description`(null 가능), `placeCount`, `createdAt`입니다.
- `CollectionVersionDetailResponse`는 위 항목에 `pinColor`, `pinIcon`(null 가능), `places`를 더합니다. `places`는 `position` 순이고 각 항목은 `position`, `placeId`(원본 장소 공개 UUID, 원본이 지워졌을 수 있음), `name`, `address`, `lat`, `lng`, `category`, `phone`, `description`, `businessHours`입니다. 이름부터 영업시간까지 모두 구매 당시 값이라 원본 장소가 바뀌어도 그대로입니다. `phone` · `description`은 null 가능(직접 추가한 장소는 상세를 복사하지 않음), `businessHours`는 없으면 빈 배열이고 각 항목은 `dayOfWeek`(0~6), `openTime` · `closeTime`(자정부터의 분, 1440을 넘는 종료는 다음 날), `closed`입니다. `imageUrl`은 구매 당시 장소 사진이며 null 가능합니다.
- 오류: 404 `COLLECTION_NOT_FOUND`(없음 · 삭제 · 형식이 틀린 id · 볼 수 없는 남의 컬렉션), 403 `COLLECTION_VERSIONS_OWNER_ONLY`(볼 수 있지만 남의 것. 구매자 포함), 404 `COLLECTION_VERSION_NOT_FOUND`(없는 번호, 1 이상 정수의 표준 표기가 아닌 번호. 예: `01`, `+1`).

**회원·관리자 환불 API (#440 · #446 · #472)**

아래 경로는 `/api/v1` 아래에 있습니다. 회원은 본인 구매만 조회·신청할 수 있고 POST에는 회원 CSRF를 적용합니다. 관리자 조회에는 활성 관리자 세션을, 승인·반려에는 활성 `SUPER_ADMIN` 또는 `OPERATOR`와 관리자 CSRF를 적용합니다. 관리자 요청 경로도 구매 ID를 사용합니다.

| 메서드 | 경로 | 요청 및 응답 | 주요 오류 |
| --- | --- | --- | --- |
| GET | `/purchases/{purchaseId}/refunds` | 200 `PurchaseRefundResponse`. 신청이 없으면 `refund: null`, `processingStatus: null` | 404 `PURCHASE_NOT_FOUND` |
| POST | `/purchases/{purchaseId}/refunds` | `{reason, detail?}` → 200 `PurchaseRefundResponse`(`REQUESTED`). 상세는 최대 300자이며 누락·null은 빈 문자열 | 400 `INVALID_INPUT`, 404 `PURCHASE_NOT_FOUND`, 409 `REFUND_BLOCKED` |
| GET | `/admin/refunds?status=PENDING\|DONE` | 200 `AdminRefundResponse[]`. 기본 `PENDING`은 `REQUESTED`·`PROCESSING`·`CANCEL_UNKNOWN`, `DONE`은 `REJECTED`·`COMPLETED` | 잘못된 필터는 400 |
| POST | `/admin/refunds/{purchaseId}` | `{approve, rejectReason?}` → 200 `AdminRefundResponse`(완료·반려), 처리 중 또는 결과 확인 중에는 202와 현재 상태. 반려 사유 필수, 최대 300자 | 400 `INVALID_INPUT`, 404 `PURCHASE_NOT_FOUND`, 409 `REFUND_BLOCKED` |

신청 사유는 `WRONG_PURCHASE` · `NOT_AS_DESCRIBED` · `CLOSED_PLACES` · `DUPLICATE` · `ETC`입니다. 승인된 본인 활성 구매로서 최초 열람 전·정산 연결 전이어야 하고, 서버 신청 시각이 결제 시각 + 168시간보다 일러야 합니다. 정확히 168시간이면 거절하며 구매당 신청은 한 건입니다. 관리자 승인은 현재 열람·정산·구매 상태를 다시 확인하고, 기한은 저장된 신청 시각으로 판단합니다. 조건 위반·중복 신청은 409 `REFUND_BLOCKED`입니다.

- `PurchaseRefundResponse`는 문자열 구매 `id`, `amount`, `purchasedAt`, `firstViewedAt`, `refundDeadline`, `refundable`, `settled`, `status`, `processingStatus`, nullable `refund`입니다.
- `AdminRefundResponse`는 문자열 구매 `id`, `collection`(`id`, `title`, `coverImageUrl`, `ownerNickname`), `buyer`(`username`, `nickname`), 원결제 `amount`, `method`, nullable `card`, `purchasedAt`, `status`, `processingStatus`, `refundDeadline`, `viewedAt`, nullable `settlementId`·`blockedReason`·`processedBy`, `refund`입니다. 승인 차단 사유는 `VIEWED`·`EXPIRED`·`SETTLED`입니다. 두 응답의 `refund`는 `reason`, `detail`, `requestedAt`, `processedAt`, `rejectReason`이며 결제 키는 포함하지 않습니다.
- 표시용 `status`는 `PAID`·`REFUND_REQUESTED`·`REFUND_REJECTED`·`REFUNDED`입니다. `processingStatus`는 환불의 실제 상태입니다. 반려되면 기존 구매 조건에 따라 열람과 정산 후보 재진입을 허용합니다. 전액 취소가 확인돼야 환불을 완료하고 권한을 회수합니다. 관리자 승인 재요청에서 `PROCESSING`·`COMPLETED`는 409 `REFUND_BLOCKED`입니다. `CANCEL_UNKNOWN`은 202로 현재 상태를 반환하고 취소는 복구 작업만 다시 시도합니다. 상세 전이와 감사 로그는 [backend 5.2.5](backend_blueprint.md#525-버전-스냅샷--첫-열람--환불)를 따릅니다.

**정산 마감 API**

활성 `SUPER_ADMIN`의 세션과 CSRF가 필요합니다(#502, `OPERATOR`도 403). `POST /api/v1/admin/settlements/close`는 `{sellerUsername, period}`를 받으며 `period`는 `YYYY-MM`입니다. 마감 생성 또는 동일 판매자·월 재요청은 200 `{id, status, year, month, sales, fees, netAmount}`을 반환합니다. 새 마감의 상태는 `PENDING`입니다. 적격 순액이 최소액 미만이면 204, 아직 마감할 수 없으면 409 `SETTLEMENT_PERIOD_OPEN`, 해당 월의 이력이 없고 더 최근 월을 이미 마감했으면 409 `SETTLEMENT_PERIOD_OUT_OF_ORDER`입니다. 기본 시간대는 `Asia/Seoul`이며 시간대를 명시적으로 비우면 503 `SETTLEMENT_ZONE_REQUIRED`입니다.

이번 기준은 `Asia/Seoul`의 다음 달 1일 00:00과 최소 정산액 100,000원입니다. 최소액은 판매 시점 금액에서 저장 수수료를 뺀 적격 판매 순액의 합계로 계산합니다. 미달·뒤늦게 적격이 된 미연결 구매는 이후 마감 후보에 남습니다. 마감 집계는 계좌·세금 계산이나 지급을 수행하지 않습니다. 세부 후보·잠금·외부 취소 정책은 [backend 5.2.6](backend_blueprint.md#526-settlement-상세-트리)를 따릅니다.


**정산 조회와 상태 전이 (#446)**

| 메서드 | 경로 | 계약 |
| --- | --- | --- |
| GET | `/admin/settlements` | 활성 관리자. `status`는 실제 상태 또는 `SCHEDULED`(PENDING·CONFIRMED·HELD), `DONE`(PAID). `q`는 크리에이터 이름 검색이며 `page`로 마감 월 최신순 조회 |
| GET | `/admin/settlements/{id}` | 활성 관리자. 판매·이력은 `salePage`, `eventPage`로 조회. 현재 계좌는 마스킹·`updatedAt`만으로 표시하고 최근 7일 변경은 경고로 제공. 계좌 조회 불가 시 `accountUnavailable` |
| GET | `/admin/settlements/accruals` | 활성 관리자. `page`별 적격 세전 누적과 환불 가능 기간·환불 처리 대기 금액 |
| GET | `/admin/settlements/creators/{id}/sales` | 활성 관리자. 회원 공개 UUID, `unit=DAY\|WEEK\|MONTH`, `page`별 집계와 전체 합계, `salePage`별 건별 판매 |
| GET | `/me/creator/earnings` | 로그인한 활성 승인 크리에이터 본인. `summary`, `payout` 누적 요약, `page`별 판매, `settlementPage`별 정산. 구매 ID, 정산 ID, 구매자, 관리자 보류 사유, 계좌 정보는 응답에서 제외 |
| POST | `/admin/settlements/{id}` | 활성 SUPER_ADMIN·OPERATOR와 CSRF. `{action: HOLD\|RELEASE, reason?}` 및 200 `{id,status}`. HOLD 사유 2~200자 필수. 중복·불가 전이 409 |
| POST | `/admin/settlements/transfers` · `/admin/settlements/paid` | 지급 정책과 증빙 미확정으로 409 `SETTLEMENT_PAYOUT_UNAVAILABLE`. 송금 파일은 제공하지 않음 |

페이지 인덱스는 0부터 시작하며 최대 25개씩 `{items,hasNext}`를 반환합니다. 기간 집계는 `rows,total,hasNext,sales`이며 관리자 판매는 구매 ID와 컬렉션 공개 UUID, 저장 수수료, 환불과 정산 연결 상태를 제공합니다. 회원 수익의 판매·정산에는 구매 ID와 정산 ID를 넣지 않습니다. 동일 시각에도 ID 순서로 안정적으로 정렬합니다. 정산·크리에이터를 찾을 수 없으면 404입니다. 자동 마감과 외부 취소는 시스템 이력을 남기며 관리자의 보류·해제는 전후 상태, 관리자, 사유, 시각을 기록합니다.

`preTaxAmount`는 판매 시점 수수료를 뺀 세전 금액입니다. 기지급 건도 표시 금액은 세전 기록이며 실지급액과 원천징수액은 제공하지 않습니다. [백엔드 정산 설계](backend_blueprint.md#526-settlement-상세-트리)

**크리에이터 등급 API (#440)**

활성 `SUPER_ADMIN` 또는 `OPERATOR`가 대상이며, 쓰기 요청은 관리자 CSRF를 검증합니다. 등급 정의 생성 · 수수료 변경(`POST` · `PATCH /admin/creator-grades`)은 `SUPER_ADMIN`만 합니다(#502). 경로 ID는 양의 내부 ID 문자열입니다. 400 `INVALID_INPUT`(형식·필수 입력 오류), 401 `UNAUTHORIZED`, 403 `FORBIDDEN` · `INVALID_CSRF_TOKEN`은 공통입니다.

| 메서드 | 경로 | 요청 및 응답 | 주요 오류와 부작용 |
| --- | --- | --- | --- |
| GET | `/admin/creator-grades` | 200 `CreatorGradeResponse[]` | 읽기 전용 |
| POST | `/admin/creator-grades` | `{name, feeRate}` → 201 `CreatorGradeResponse` | 새 등급 생성·감사 기록. 409 `CREATOR_GRADE_NAME_TAKEN` |
| PATCH | `/admin/creator-grades/{gradeId}` | `{feeRate}` → 200 `CreatorGradeResponse` | 수수료율만 변경하고 감사 기록. 404 `CREATOR_GRADE_NOT_FOUND` |
| GET | `/admin/creators/{userId}/grade` | 200 `CreatorGradeAssignmentResponse` | 읽기 전용. 404 `CREATOR_NOT_FOUND` |
| PUT | `/admin/creators/{userId}/grade` | `{gradeId}` → 200 `CreatorGradeAssignmentResponse` | 활동 중 승인 크리에이터에 실제 등급 배정·감사 기록. 404 `CREATOR_NOT_FOUND` · `CREATOR_GRADE_NOT_FOUND`, 409 `CREATOR_GRADE_NOT_ASSIGNABLE` |

`CreatorGradeResponse`는 `id`, `name`, `feeRate`, `createdAt`입니다. 배정 응답은 `creatorId`, `userId`, `status`, `gradeId`, `feeRate`이며 미배정이면 등급과 수수료율이 null일 수 있습니다. 등급명은 공백만으로 구성할 수 없고 최대 255자입니다. 수수료율은 0~1 사이 소수 둘째 자리까지이며 범위를 벗어나면 400 `INVALID_CREATOR_FEE_RATE`입니다.

**DB 및 환경**

- `V202612041800__create_collection_purchases.sql`은 구매자·판매자·컬렉션·결제·버전 참조, 구매 금액·수수료율·수수료액, 구매 상태·최초 열람·정산 연결·시각 컬럼을 가진 `collection_purchases`를 생성합니다. `payment_id` UNIQUE, `(user_id, collection_id) WHERE status = 'ACTIVE'` 부분 UNIQUE, 버전과 컬렉션의 복합 FK를 적용합니다. 구매 금액은 500~50,000원이고 수수료율(`NUMERIC(5,2)`)은 0~1, 수수료액은 0 이상입니다.
- 등급 API는 기존 `creator_grades`와 `creators.grade_id`를 사용합니다. 등급 이름 UNIQUE와 등급 참조 FK는 기존 제약입니다.
- `V202612080010__add_collection_version_place_images.sql`은 `collection_version_places`에 `image_url`과 `image_media_id`를 추가합니다. `image_media_id`는 `media_files` FK(`ON DELETE RESTRICT`)라 구매 버전이 쓰는 미디어 행은 지울 수 없습니다.
- `V202612080020__reject_empty_place_locations.sql`은 `places.location`의 빈 좌표를 막는 CHECK를 추가합니다. 빈 좌표 행이 이미 있으면 `NOT VALID`로 두어 배포를 멈추지 않고 새 쓰기만 막으며, 공개 장소 수·판매 잠금 함수에서 빈 좌표를 뺍니다.
- `V202612041900__constrain_payment_amount.sql`은 `payments.amount > 0` CHECK를 추가합니다. `payments.order_id` UNIQUE는 기존 `V202612041606__create_payments.sql`의 제약입니다. 승인 복구·보상은 기존 결제 컬럼을 재사용합니다. 환불·정산 테이블과 배포 전 FK 점검은 [backend 5.2.6](backend_blueprint.md#526-settlement-상세-트리)을 따릅니다.
- 실제 프론트는 서버의 `canPurchase`를 사용하며 현재 SDK는 테스트 클라이언트 키로 연결합니다. Mock은 서버 가격으로 `READY` 주문을 만들고 본인 목록을 반환하지만, confirm은 409 `PAYMENT_FAILED`로 처리해 구매 권한을 만들지 않습니다. Mock 상세의 `canPurchase`는 false입니다.

**후속 범위**

- 실제 정산 지급 및 관리자 정산 페이지 전체의 실제 API 연결, 미확정 환불 수동 종료·재승인.


DB는 `collections.sale_enabled`와 `collection_versions` · `collection_version_places`입니다. 스냅샷은 추가만 가능하고 구매 당시 사진 주소와 미디어 id를 함께 저장합니다. 저장 구현은 구매 확정용 내부 서비스이며, 컬렉션 수정 API가 버전 행을 만들지 않습니다. 소유자는 위 판매 버전 API로 조회합니다.

### 5.23 프로필 사진 (#459)

프로필 사진은 피드 · 댓글 · 채팅 등 여러 화면에서 누구나 보므로 **공개 저장소**에 두고, 서명 없는 공개 주소를 `profileImageUrl`에 그대로 씁니다. 경로 앞에는 `/api/v1`이 붙고, 모두 로그인 · CSRF가 필요합니다.

| 할 일 | 요청 | 응답 · 오류 |
| --- | --- | --- |
| 사진 올리기 | `POST /media/presigned { …, purpose: "PROFILE_IMAGE" }` → 저장소 PUT → `POST /media/{id}/confirm` | 확인 응답의 `url`이 공개 주소. 게시물 사진처럼 파일 내용(형식 · 긴 변 4096px)도 확인해서 아니면 400 `MEDIA_FILE_MISMATCH` · `MEDIA_IMAGE_TOO_LARGE`. 공개 저장소 설정이 없으면 503 `MEDIA_STORAGE_UNAVAILABLE` |
| 바꾸기 | `PUT /me/profile-image { mediaId }` (`mediaId`는 문자열) | 200 바뀐 내 정보(`GET /me`와 같은 모양). `mediaId`가 없거나 양의 정수가 아니면 400 `INVALID_INPUT` |
| 기본 이미지로 | `DELETE /me/profile-image` (없어도 그대로) | 200 바뀐 내 정보(`profileImageUrl: null`) |

- **사진 오류(바꾸기):** 내가 올린 사진이 아니거나 없음 404 `MEDIA_NOT_FOUND`, 업로드 확인 전 400 `MEDIA_NOT_UPLOADED`, 실패한 사진 409 `MEDIA_UPLOAD_FAILED`, 다른 용도(게시물 · 채팅 · 그룹 등) 사진 400 `MEDIA_PURPOSE_MISMATCH`.
- **온보딩:** 가입 전에는 로그인 상태가 아니라 업로드 API를 부를 수 없습니다. 앨범에서 고른 사진은 미리보기만 하고, 가입(`POST /auth/signup`, `useSocialProfileImage: false`)이 끝난 직후 위 흐름으로 올립니다. 사진이 실패해도 가입은 그대로입니다.
- **바꾸기 전 사진 · 탈퇴한 회원의 사진 파일**은 지우지 않습니다(그룹 대표 사진과 같음). 정리는 별도 이슈입니다. 탈퇴 익명화는 지금처럼 `profileImageUrl`만 지웁니다.

### 5.24 관리자 약관 현황 (#472)

경로 앞에는 `/api/v1`이 붙습니다. `SUPER_ADMIN` · `OPERATOR`가 호출할 수 있고 `STAFF`는 403입니다(5.28). 응답 필드는 `frontend/src/app/(admin)/admin/notices/_api/termsApi.ts`와 같습니다.

`GET /admin/terms`의 `members`는 탈퇴하지 않은 회원 수입니다. `versions`는 종류마다 시행일이 오래된 순이고, 아직 시행 전인 버전도 포함합니다. 지금 시행 중인 버전은 시행일이 `generatedAt` 이전인 것 중 가장 늦은 것입니다. `agreed`는 그 버전에 철회하지 않은 동의를 한 탈퇴하지 않은 회원 수이고, 버전 이력에만 씁니다. 한 회원이 여러 버전에 동의한 경우 더하지 않습니다.

`validAgreed`는 그 종류에서 이미 시행된 재동의 필요 버전 중 가장 늦은 것을 기준으로, 그 버전이나 그 뒤에 시행되는 버전에 동의한 회원 수입니다. 재동의 필요 버전이 없으면 철회하지 않은 동의는 모두 유효합니다. 철회한 동의와 탈퇴한 회원은 빼며, 현재 버전의 `agreed` 이상이고 `members` 이하입니다. 미동의 회원은 화면이 `members - validAgreed`로 계산합니다.

### 5.25 관리자 유입과 재방문 (#472)

경로 앞에는 `/api/v1`이 붙습니다. `SUPER_ADMIN` · `OPERATOR`가 호출할 수 있고 `STAFF`는 403입니다(5.28). 응답 필드는 `frontend/src/app/(admin)/admin/analytics/_api/trafficApi.ts`와 같습니다. 날짜는 한국 시간이고 원본은 `daily_visits`입니다. IP와 기기 정보는 없습니다.

방문 수집은 `POST /visits`입니다. 비로그인도 호출할 수 있고 CSRF가 필요합니다. 본문은 `{visitorId, source?}`이며 `visitorId`는 필수 UUID, `source`는 최대 200자입니다. 성공은 204입니다. `visitorId`가 없으면 `visitorId는 필수입니다.`, `source`가 200자를 넘으면 `source는 200자 이하여야 합니다.`와 함께 400 `INVALID_INPUT`입니다. UUID 형식 오류와 깨진 JSON은 5.2의 기본 문구로 400 `INVALID_INPUT`입니다.

`GET /admin/stats/inflow?days=`의 `days`는 7, 30, 90입니다. 빠지면 30이고 그 밖이거나 정수 형식이 아니면 400 `INVALID_INPUT`입니다. `to`는 오늘이고 `from`은 오늘을 포함한 시작일입니다. `previousVisitors`와 `previousSignups`는 바로 앞의 같은 길이 기간입니다.

`visitors`는 기간 안의 서로 다른 `visitor_id`이고, 한 사람은 그 기간에 처음 남은 출처 하나에만 셉니다. 같은 시각이면 비로그인 행을 먼저 봅니다. `sources`의 `visitors` 합과 같습니다. `signups`는 그 기간에 가입한 회원 수이고 `sources`의 `signups` 합과 같습니다. 가입 출처는 기간 밖을 포함한 첫 방문이며, 같은 `visitor_id`의 비로그인 행만 함께 봅니다. 그 브라우저로 로그인한 다른 회원의 방문은 넣지 않습니다. 방문이 없으면 출처는 null입니다. 일별 `bySource`는 그날 처음 남은 출처이고 값의 합은 그날 `visitors`와 같습니다. 직접 방문은 `source`가 null이고 `bySource`의 키는 빈 문자열입니다. 기록이 없는 날도 0으로 채웁니다.

`GET /admin/stats/retention`의 `asOf`는 어제입니다. `dau`는 그날, `wau`는 그날까지 7일, `mau`는 그날까지 30일에 방문한 `user_id` 수입니다. `daily`는 `asOf`까지 30일이고 빈 날은 0입니다. `members`는 그날 로그인한 서로 다른 `visitor_id`이고 `guests`는 로그인하지 않은 `visitor_id`입니다. 같은 날 둘 다 있으면 회원으로만 셉니다. `cohorts`는 이번 주 월요일까지 8주이고 오래된 순입니다. `size`는 그 주 월요일부터 일요일까지 가입한 회원 수입니다. `retained[k]`는 가입 다음 주부터 k+1주째에 한 번이라도 방문한 회원 수입니다. 일요일이 `asOf` 이전인 주만 넣고, 방문이 없어도 0을 넣습니다. 아직 끝나지 않은 주는 배열에 없습니다.

`GET /admin/stats/returning-engagement`는 같은 관리자 권한으로 GA4의 페이지별 재방문 참여 시간을 조회합니다. 기간은 한국 시간 기준 어제까지 30일입니다. 운영 프론트 호스트와 공개 식별자 또는 고정 경로로 표시할 수 있는 주요 페이지를 대상으로, GA4의 `newVsReturning=returning`과 페이지별 활성 사용자 집계를 사용합니다. Pickong 회원 ID나 가입 주차와 대조하지 않습니다.

응답은 `{from, to, status, limited, pages}`입니다. `pages`는 `{path, activeUsers, averageEngagementSeconds, engagementSeconds}` 형식으로, 총 참여 시간(`engagementSeconds`) 내림차순 상위 10개입니다. 총 참여 시간이 같으면 활성 사용자 수 내림차순, 페이지 경로 오름차순으로 정렬합니다. 평균 참여 시간은 화면이 활성 상태였던 시간의 합 ÷ 재방문 활성 사용자 수로 계산합니다. 화면의 참여 시간 비중은 각 페이지의 총 참여 시간(`engagementSeconds`)을 표시된 페이지들의 총 참여 시간 합계로 나눕니다. 도넛은 최대 5개 페이지를 개별 표시하고 나머지는 기타로 묶습니다. GA4 제한 또는 샘플링 정보가 있으면 `limited`에 표시합니다. 데이터 없음은 `AVAILABLE`과 빈 목록, 설정 없음은 `NOT_CONFIGURED`, 설정 오류나 외부 조회 실패는 `UNAVAILABLE`로 구분합니다. 개발용 Mock은 `NOT_CONFIGURED`와 빈 목록을 반환합니다.

### 5.26 관리자 매출 (#442)

경로 앞에는 `/api/v1`이 붙습니다. 활성 `SUPER_ADMIN`만 호출할 수 있고, 그 외 관리자는 403 `FORBIDDEN`입니다. 응답 필드는 `frontend/src/app/(admin)/admin/sales/_api/salesApi.ts`와 같습니다.

집계 기준은 `collection_purchases`입니다. `payments`가 `APPROVED`인 합은 쓰지 않습니다. 판매 시각은 구매 `created_at`, 환불 시각은 완료된 환불의 `refunds.completed_at`입니다. 구매 행 `updated_at`은 쓰지 않습니다. 정산 연결로 그 시각이 바뀌어도 환불 날짜는 그대로입니다. 기간은 한국 시간 날짜의 시작 시각 이상, 다음 날 시작 시각 미만으로 `created_at`과 `completed_at`에 직접 겁니다. `from`과 `to`는 둘 다 포함합니다. 기간은 1일에서 366일까지입니다. 수수료는 저장된 `fee_amount`의 합이며 수수료율로 다시 계산하지 않습니다. 삭제되거나 숨겨진 컬렉션과 탈퇴한 판매자도 포함합니다. 탈퇴한 판매자의 `sellerUsername`은 null이고 `sellerId`는 회원 공개 id입니다. 금액은 원 단위 정수입니다.

`GET /admin/sales/report`는 기간 합계, 바로 앞의 같은 길이 기간, 빈 날도 0으로 채운 일별 합계, 순 거래액 상위 10개 컬렉션과 판매자, 기간과 관계없는 확인 필요 결제를 반환합니다. 확인 필요 결제는 `APPROVING`이면 `STUCK_APPROVING`, `CANCEL_NOT_FULL` 또는 `PG_RESPONSE_MISMATCH`이면 `PG_MISMATCH`, 조회 식별이 다르거나 구매 금액과 결제 금액이 다르면 `AMOUNT_MISMATCH`, 승인됐는데 구매 행이 없으면 `MISSING_PURCHASE`입니다.

`GET /admin/sales/ledger`와 `GET /admin/sales/collections`, `GET /admin/sales/sellers`는 `page`가 0부터이고 한 쪽에 20개입니다. 컬렉션과 판매자 응답의 `totals`는 쪽과 관계없는 기간 합계입니다. `GET /admin/sales/monthly?year=`는 1월부터 이번 달까지이고, 지난 해는 12월까지입니다. 지난 달은 `closed`가 true입니다. CSV는 `GET /admin/sales/ledger.csv`와 `GET /admin/sales/monthly.csv`입니다. 받을 때마다 관리자, 시각, 기간을 감사 기록에 남깁니다.

이 API는 정산 마감, 송금, 환불 승인을 하지 않습니다.

### 5.27 관리자 운영 상태 (#472)

경로 앞에는 `/api/v1`이 붙습니다. 관리자면 호출할 수 있습니다. 응답 필드는 `frontend/src/app/(admin)/admin/_api/operationsApi.ts`의 `SystemStatus`와 같습니다.

`GET /admin/system-status`는 기존 항목(확인 시각, 구성 요소, 가동 시간, 메모리, 디스크, 최근 24시간 가져오기 실행과 실패, 알림 설정)에 `app`, `traffic`, `jobs`를 항상 붙입니다.

- `app.environment`는 활성 프로필이 `prod`이면 `PROD`, `dev`이면 `DEV`, 그 외에는 `LOCAL`입니다. `prod`가 있으면 `DEV`보다 우선합니다.
- `app.version`과 `app.commit`은 `APP_VERSION`, `APP_COMMIT`입니다. 없으면 버전은 `0.0.1-SNAPSHOT`, 커밋은 `unknown`입니다.
- `app.builtAt`은 `APP_BUILT_AT`(ISO-8601)입니다. 없거나 형식이 아니면 이 프로세스의 시작 시각입니다.
- `app.paymentMode`는 `TossKeyPolicy`로만 판단합니다. 시크릿이 없으면 `NOT_CONFIGURED`, `test_sk`로 시작하면 `TEST`, `live_sk`로 시작하면 `LIVE`, 그 외에는 `NOT_CONFIGURED`입니다. 키 값은 응답에 넣지 않습니다. 운영인데 `LIVE`가 아니면 화면이 경고합니다.
- `traffic`은 이 프로세스가 받은 최근 24시간 HTTP 요청입니다. 다시 시작하면 0부터입니다. `serverErrors24h`는 상태 코드 500 이상, `slowRequests24h`는 걸린 시간이 1초 이상입니다. `p95Ms`는 그 요청의 95%가 끝난 구간 상한(밀리초)이고, 10초를 넘는 구간에 들어가면 그중 가장 긴 시간입니다. 요청이 없으면 0입니다. `/actuator` 경로는 세지 않습니다.
- `jobs`는 `@Scheduled` 작업입니다. 한 번도 실행되지 않았으면 `lastRunAt`, `lastResult`, `lastDurationMs`가 null이고 `nextRunAt`은 다음 예정 시각입니다. 예정 시각이 지난 뒤에야 다음 시각으로 바꿉니다. `fixedDelay`는 끝난 시각에 지연을, `fixedRate`는 이전 예정 시각에 주기를 더한 값이고, 작업이 주기보다 오래 걸려 그 값이 이미 지났으면 지금으로 기록합니다. 예약 작업 스레드 수는 `SCHEDULING_POOL_SIZE`(기본 4)입니다. `failures24h`는 이 프로세스에서 최근 24시간 동안 예외로 끝난 횟수입니다. 다시 시작하면 실행 기록은 비웁니다.
- `refreshReuse`(#540)는 오늘을 포함한 최근 `days`(7)일(한국 시간) 동안 폐기된 Refresh Token이 다시 온 경우입니다. DB에 일별로 쌓여 재시작 · 배포해도 남고, 90일 지난 날은 매일 지웁니다. 집계를 읽지 못하면 null이고 화면은 그 칸을 그리지 않습니다. `graceRetries`는 재시도 유예(30초) 안이라 로그인을 유지한 수, `revoked`는 재사용(탈취 의심)으로 세션을 끊은 수입니다. `revokedByReason`은 끊은 원인별 `{ reason, count }`(있는 것만): `GRACE_EXPIRED` 유예가 지난 재사용, `SESSION_ENDED` 유예 안이지만 이미 끝난 세션(로그아웃 · 제재 · 앞선 재사용 감지), `CONCURRENT` 동시 재시도 중 앞 요청이 먼저 바꿈. `elapsed`는 폐기 후 다시 오기까지 걸린 시간 구간별 `{ bucket, graceRetries, revoked }`로, 모든 구간을 짧은 순(`UNDER_30S` · `UNDER_5M` · `UNDER_1H` · `UNDER_1D` · `OVER_1D`, 아래 경계 포함)으로 보냅니다. 회원 id · 토큰은 저장하지 않습니다. 기준값 알림(Discord)은 데이터를 본 뒤 후속으로 정합니다.

### 5.28 관리자 역할과 계정 관리 (#502)

관리자는 3단계입니다. 위 등급만 아래 등급을 관리하고, 자기 자신과 같은 등급 이상은 관리할 수 없습니다.

| 역할 | 코드 | 관리 대상 |
| --- | --- | --- |
| 최고 관리자 (1명) | `SUPER_ADMIN` | 관리자 · 스태프 · 회원. 화면 · API로 만들거나 정지 · 삭제할 수 없습니다 |
| 관리자 | `OPERATOR` | 스태프 · 회원 |
| 스태프 | `STAFF` (옛 `CS`) | 회원 |

**메뉴별 권한.** 서버가 같은 기준으로 403 `FORBIDDEN`을 돌려주고, 화면은 메뉴와 버튼을 숨깁니다. 기준 표는 백엔드 `AdminPermission`과 프론트 `admin/_lib/permissions.ts`입니다.

| 영역 | 기능 (API) | 최고 | 관리자 | 스태프 |
| --- | --- | --- | --- | --- |
| 회원 | 조회, 경고 · 기간 정지 (`/admin/users`) | ○ | ○ | ○ |
| | 영구 정지, 제재 해제 | ○ | ○ | ✕ |
| 콘텐츠 | 게시물 · 댓글 숨김, 신고 처리 (`/admin/feeds` · `/admin/comments` · `/admin/reports`) | ○ | ○ | ○ (영구 정지 처리는 ✕) |
| 장소 | 제보 심사, 지도 조회 (`/admin/place-submissions` · `GET /admin/places`) | ○ | ○ | ○ |
| | 지도 장소 쓰기, 사진 업로드 (`/admin/places` 쓰기 · `/admin/media`) | ○ | ○ | ✕ |
| 분석 | 대시보드 통계 · 유입 · 활성 · 성과 · 탈퇴 (`/admin/stats/**`) | ○ | ○ | ✕ |
| 크리에이터 | 심사, 등급 부여 (`/admin/creators/**`) | ○ | ○ | ✕ |
| | 등급 정의 생성 · 수수료 변경 (`/admin/creator-grades` 쓰기) | ○ | ✕ | ✕ |
| 매출 | 환불 처리 (`/admin/refunds`) | ○ | ○ | ✕ |
| | 정산 조회 · 상태 전이 (`GET /admin/settlements/**` · `POST /admin/settlements/{id}`) | ○ | ○ | ✕ |
| | 매출 조회 (`/admin/sales/**`), 정산 마감 (`/admin/settlements/close`) | ○ | ✕ | ✕ |
| 시스템 | 감사 기록 전체 (`/admin/audit-logs`) | ○ | ✕ | ✕ |
| | 관리자 계정 (`/admin/accounts/**`) | ○ | ○ (스태프만) | ✕ |
| | 관리자 접속 기록 (`/admin/access-logs`) | ○ | ○ (본인 · 스태프 · 없는 아이디) | ✕ |
| | 관리자 화면 IP 차단 · 해제 (`/admin/ip-blocks`) | ○ | ○ (해제는 관리자가 막은 것만) | ✕ |
| | 약관 현황 (`/admin/terms`), 운영 상태 (`/admin/system-status`) · 유료 API 사용량 (`GET /admin/api-usage`) 조회 | ○ | ○ | ✕ |
| | 유료 API 월 한도 변경 (`PUT /admin/api-usage/{id}/limit`) | ○ | ✕ | ✕ |

역할과 활성 상태는 매 요청 DB에서 다시 읽습니다. 그래서 정지 · 삭제 · 역할 변경은 그 관리자의 다음 요청부터 바로 적용되고, 정지 · 삭제된 관리자의 세션은 401로 끊깁니다.

**계정 관리 API.** 경로 앞에는 `/api/v1`이 붙고, 쓰기는 관리자 CSRF가 필요합니다. 경로 ID는 양의 내부 ID 문자열입니다. 볼 수 없는 계정은 404 `ADMIN_NOT_FOUND`, 볼 수 있지만 관리할 수 없으면(본인 · 같은 등급 이상) 403 `FORBIDDEN`입니다.

| Method · 경로 | 요청 | 성공 · 주요 오류 |
| --- | --- | --- |
| `GET /admin/accounts` | | 200 `AdminAccount[]`. 최고 관리자는 모두, 관리자는 본인과 스태프. 등급 높은 순 → 아이디 순 |
| `GET /admin/accounts/{id}` | | 200 `AdminAccount` |
| `GET /admin/accounts/{id}/actions?page=` | `page`는 0부터, 50건씩 | 200 `{items, hasNext}`. 그 관리자가 한 작업만 최신순이며 항목 형식은 `GET /admin/audit-logs`와 같습니다. `page`가 정수가 아니면 400 `INVALID_INPUT` |
| `POST /admin/accounts` | `{username, password, role}`. `role`은 `OPERATOR` · `STAFF` | 201 `AdminAccount`. 400 `INVALID_ADMIN_USERNAME` · `INVALID_ADMIN_PASSWORD`, 409 `ADMIN_USERNAME_TAKEN` |
| `POST /admin/accounts/{id}/suspend` | `{reason}` 필수 | 200 `AdminAccount`. 무기한 정지. 400 `INVALID_ADMIN_REASON`, 409 `ADMIN_STATUS_CONFLICT`(ACTIVE가 아님) |
| `POST /admin/accounts/{id}/restore` | | 200 `AdminAccount`. 409 `ADMIN_STATUS_CONFLICT`(정지 상태가 아님) |
| `DELETE /admin/accounts/{id}` | `{reason}` 필수 | 200 `AdminAccount`(`status: DELETED`). 되돌릴 수 없습니다. 409 `ADMIN_STATUS_CONFLICT`(이미 삭제) |
| `PATCH /admin/accounts/{id}/role` | `{role}` (`OPERATOR` · `STAFF`) | 200 `AdminAccount`. 최고 관리자만 |
| `PUT /admin/accounts/{id}/password` | `{password}` | 204. 비밀번호 초기화. 이미 로그인한 그 관리자의 세션은 다음 요청부터 끊기며(401), 새 비밀번호로 다시 로그인해야 합니다 |

- `AdminAccount`는 `{id, username, role, status, statusReason, statusChangedAt, createdBy, lastLoginAt, createdAt, actionCount, lastActionAt, manageable, roleChangeable, self}`입니다. `status`는 `ACTIVE` · `DISABLED`(정지) · `DELETED`(삭제), `statusReason`은 정지 · 삭제 사유입니다. `createdBy`는 만든 관리자의 아이디(`username` 문자열, 숫자 id 아님)이고 SQL로 넣은 계정이면 null입니다. `manageable`은 정지 · 해제 · 삭제 · 비밀번호 초기화를, `roleChangeable`은 역할 변경을 할 수 있는지, `self`는 요청한 본인인지입니다.
- 아이디는 영문 소문자로 시작하는 4~30자(영문 소문자 · 숫자 · `_` `.` `-`)이고, 삭제된 계정의 아이디도 다시 쓰지 않습니다. 비밀번호는 8자 이상 72바이트 이하이며 영문과 숫자를 함께 씁니다. 사유는 최대 200 Unicode 코드 포인트이고 공백만은 안 됩니다.
- 삭제는 행을 지우지 않습니다. 작업 기록(`admin_action_logs`)이 관리자를 참조하기 때문입니다.
- 모든 변경은 작업 기록에 `target_type=ADMIN`으로 남습니다. 행동은 `CREATE_ADMIN_ACCOUNT`(detail `{"role"}`), `SUSPEND_ADMIN_ACCOUNT` · `DELETE_ADMIN_ACCOUNT`(reason = 사유), `RESTORE_ADMIN_ACCOUNT`, `CHANGE_ADMIN_ROLE`(detail `{"from","to"}`), `RESET_ADMIN_PASSWORD`(비밀번호는 남기지 않음)입니다. 감사 기록의 `targetName`은 대상 관리자 아이디입니다.
- `GET /admin/auth/me`와 로그인 응답은 `{id, username, role, sessionKey}`입니다. 로그인에 성공하면 `lastLoginAt`을 남깁니다.

**관리자 접속 기록과 IP 차단.** 경로 앞에는 `/api/v1`이 붙고, 쓰기는 관리자 CSRF가 필요합니다.

| Method · 경로 | 요청 | 성공 · 주요 오류 |
| --- | --- | --- |
| `GET /admin/access-logs` | `event?`(`LOGIN_SUCCESS` · `LOGIN_FAILURE` · `LOGOUT`), `ip?`, `username?`, `adminId?`, `from?` · `to?`(한국 날짜, 양 끝 포함), `page`(0부터, 50건씩) | 200 `{items, hasNext}`. 최신순. `from` · `to`가 날짜가 아니거나 `page`가 정수가 아니거나 `adminId`가 양의 정수가 아니면 400 `INVALID_INPUT` |
| `GET /admin/ip-blocks` | `status?`(`ACTIVE` 기본 · `ENDED`), `page` | 200 `AdminIpBlock[]`, 50건씩 최신순. `page`가 정수가 아니면 400 `INVALID_INPUT` |
| `POST /admin/ip-blocks` | `{ip, duration, reason}`. `duration`은 `1H` · `1D` · `7D` · `30D` · `PERMANENT` | 201 `AdminIpBlock`. 400 `INVALID_IP` · `CANNOT_BLOCK_OWN_IP` · `INVALID_ADMIN_REASON`, 409 `ADMIN_IP_ALREADY_BLOCKED` |
| `DELETE /admin/ip-blocks/{id}` | 선택 본문 `{reason}` | 200 `AdminIpBlock`. 403 `FORBIDDEN`(관리자가 최고 관리자의 차단을 풀 때), 409 `ADMIN_IP_BLOCK_ENDED` |

- 접속 기록 항목은 `{id, createdAt, event, failureReason, adminId, username, adminRole, ip, userAgent, ipBlocked}`입니다. `failureReason`은 실패일 때만 `BAD_CREDENTIALS`(없는 아이디 · 틀린 비밀번호) · `INACTIVE_ACCOUNT`(비밀번호는 맞지만 정지 · 삭제 계정) · `BLOCKED_IP` · `TOO_MANY_ATTEMPTS`이고, 로그인 응답은 사유와 상관없이 401입니다(차단 IP만 403). 없는 아이디로 실패하면 `adminId` · `adminRole`이 null이고 `username`은 입력한 값입니다. `ipBlocked`는 그 IP가 지금 차단 중인지입니다. 비밀번호는 남기지 않습니다.
- 관리자(OPERATOR)는 본인 · 스태프 · 없는 아이디의 기록만 봅니다. 최고 관리자 · 다른 관리자의 기록은 보이지 않습니다.
- `AdminIpBlock`은 `{id, ip, reason, blockedBy, blockedByRole, createdAt, expiresAt, releasedAt, releasedBy, releaseReason, active, releasable}`입니다. `expiresAt`이 null이면 무기한이고, 지나면 저절로 풀린 것(`ENDED`)으로 봅니다. `releasable`은 요청한 관리자가 지금 풀 수 있는지입니다.
- 차단된 IP는 관리자 로그인과 `/admin/**` 전체가 403 `ADMIN_IP_BLOCKED`입니다. 회원 API는 막지 않습니다. IP는 IPv4 · IPv6 주소 하나만 받습니다(대역 차단 없음).
- 차단 · 해제는 작업 기록에 `BLOCK_ADMIN_IP` · `UNBLOCK_ADMIN_IP`(target_type=`IP_BLOCK`, detail에 IP와 기간)로 남고, 감사 기록의 `targetName`은 IP입니다.
- **실제 IP:** 운영은 호스트 프록시 → nginx → Next → 백엔드입니다. 백엔드는 상대가 내부 주소일 때만 `X-Forwarded-For`를 보고, 오른쪽부터 내부 주소를 건너뛴 첫 공인 주소를 씁니다(`common.web.ClientIp`). 호스트 프록시가 `X-Forwarded-For`에 실제 주소를 덧붙여야 맞게 동작합니다.

### 5.29 관리자 컬렉션 관리

경로 앞에는 `/api/v1`이 붙습니다. 활성 관리자는 컬렉션을 조회하고 숨김과 숨김 해제를 할 수 있습니다. 판매 중지와 판매 중지 해제는 관리자(OPERATOR) 이상, 환불 제외 판매액은 최고 관리자만 볼 수 있습니다.

| 경로 | 요청 및 응답 |
| --- | --- |
| `GET /admin/collections` | `filter=ALL\|PAID\|FREE\|HIDDEN\|SALE_STOPPED`, 제목이나 소유자 아이디 검색 `q`, 0부터 시작하는 `page`. 삭제된 컬렉션은 제외하고 최신 등록순으로 20개씩 `{items, hasMore}` 반환. 항목에 `salesCount`, `ratingAverage`, `ratingCount`를 포함 |
| `GET /admin/collections/{collectionId}` | 공개 UUID 사용. 목록 요약과 설명, 장소 순서, 최근 신고 20건, 처리 중인 환불 수, 환불 제외 판매액(`netSales`) 반환. 구매 건수(`purchaseCount`)는 환불 건도 포함합니다. `salesCount`는 `ACTIVE` 구매만 셉니다. `ratingAverage`는 별점 평균(없으면 null, 소수 한 자리)이고 `ratingCount`는 별점을 남긴 사람 수입니다. `netSales`는 `ACTIVE` 구매 금액의 합계로, 환불 완료 건을 제외하지만 수수료는 차감하지 않습니다. 최고 관리자 외에는 `null` |
| `PATCH /admin/collections/{collectionId}` | CSRF와 함께 `{action, reason}`. `HIDE`, `RESTORE`, `BLOCK_SALE`, `UNBLOCK_SALE` 및 공백이 아닌 사유 200자 이내. 성공 204, 권한 부족 403, 삭제 또는 없는 컬렉션 404, 현재 상태와 충돌 409 |

숨기면 `sale_enabled`를 끄고 신규 판매가 중지되며 구매 버전은 유지됩니다. 관리자가 판매 중지한 컬렉션은 소유자가 다시 판매할 수 없습니다. 숨김 해제와 판매 중지 해제는 판매를 자동으로 시작하지 않습니다. 조치와 감사 기록은 한 트랜잭션에서 반영합니다. 직접 조치는 기존 신고를 자동 종료하지 않습니다. 신고 내역 조회는 저장된 신고를 표시하며 회원의 컬렉션 신규 신고 접수 범위는 그대로입니다.

### 5.30 회원 문의 (#556)

로그인 회원은 `POST /inquiries`로 문의를 접수합니다. 본문은 `{type, content}`이고 유형은 `ACCOUNT`, `PLACE`, `CONTENT`, `PAYMENT`, `OTHER` 중 필수 선택입니다. 내용은 공백만 입력할 수 없고 최대 2,000자입니다. 성공 시 201과 문의를 반환합니다. `GET /inquiries?page=0`은 본인의 문의를 최신순으로 20건씩 `{items, hasNext}`로 반환합니다. `GET /inquiries/{inquiryId}`는 본인 문의 상세만 조회하며 타인의 ID는 404입니다. `DELETE /inquiries/{inquiryId}`는 접수 중인 본인 문의만 취소하고 204를 반환합니다. 취소된 문의는 기록으로 남고 재취소나 처리 완료된 문의 취소는 409입니다.

활성 관리자는 `GET /admin/inquiries?status=ALL|PENDING|RESOLVED|CANCELLED`로 최근 문의 100건을 조회합니다. `POST /admin/inquiries/{id}/resolve`는 접수된 문의를 처리 완료로 바꾸고 처리 관리자와 시각을 기록합니다. 취소된 문의는 처리할 수 없습니다. 처리하면 관리자 작업 기록(`RESOLVE_INQUIRY`)에 남습니다. 회원이 탈퇴하면 문의 내용을 "탈퇴로 삭제된 문의"로 바꾸고 유형, 상태, 접수와 처리 시각은 통계를 위해 남깁니다. 모든 경로 앞에는 `/api/v1`이 붙습니다.

활성 관리자는 `PATCH /admin/inquiries/{id}/analysis`에 `{issueKind, rootCause}`를 보내 문의의 문제 종류와 원인을 기록하거나 수정합니다. 문제 종류는 `BUG`, `USABILITY`, `POLICY`, `FEATURE_REQUEST`, `OTHER`이고 원인은 `PRODUCT`, `INFORMATION`, `POLICY`, `EXTERNAL`, `UNKNOWN`입니다. 두 값 모두 필수이며, 값이 빠졌거나 목록에 없는 값이거나 JSON이 깨졌으면 400 `INVALID_INPUT`, 없는 문의는 404 `INQUIRY_NOT_FOUND`입니다. 문의가 접수 중이거나 처리 완료 또는 취소된 상태여도 분류할 수 있으며, 분류가 문의 처리 상태를 바꾸지는 않습니다. 관리자 목록에는 `issueKind`와 `rootCause`가 없으면 `null`로 포함됩니다. 분류 변경은 관리자 작업 기록(`CLASSIFY_INQUIRY`)에 남깁니다. 회원 문의 응답에는 분석 필드를 넣지 않습니다.

**VOC 개선 과제.** 활성 관리자는 `GET /admin/voc/improvements`로 `{id, title, status, releasedAt, linkedInquiries}` 목록을 조회하고(만들거나 상태를 저장한 시각의 내림차순이라 상태를 저장한 과제가 맨 위로 올라갑니다) `POST`에 `{title}`을 보내 과제를 만듭니다(201, `{id}`). 제목은 공백 제거 후 1~160자입니다. `PATCH /admin/voc/improvements/{id}`에 `{status}`를 보내 `OPEN`, `IN_PROGRESS`, `RELEASED`로 변경합니다(204). 상태가 빠졌거나 목록에 없는 값, 제목이 빈 값이나 160자 초과, 연결 본문의 잘못된 UUID, 깨진 JSON은 400 `INVALID_INPUT`입니다. 적용 완료 시각은 `RELEASED`로 전환할 때 기록하고 같은 상태를 다시 보내면 유지합니다. 다른 상태로 돌아가면 적용 시각을 비웁니다. `PUT /admin/inquiries/{id}/improvement`에 `{improvementId}`를 보내 연결하며 `null`이면 연결을 해제합니다(204). 없는 문의는 404 `INQUIRY_NOT_FOUND`, 없는 과제는 404 `VOC_IMPROVEMENT_NOT_FOUND`입니다. 문의 처리 상태는 바꾸지 않습니다. 관리자 문의 목록에만 `improvementId`를 추가하고 회원 응답에는 노출하지 않습니다. 생성, 상태 변경, 연결은 관리자 작업 기록과 같은 트랜잭션으로 저장합니다. 과제 제목에는 회원 정보나 문의 원문을 옮기지 않습니다.

**VOC 분석 (#558).** 활성 관리자(분석 권한)는 `GET /admin/stats/inquiries?days=`로 문의 통계를 조회합니다. `days`는 7, 30, 90이고 빠지면 30이며 그 밖이면 400 `INVALID_INPUT`입니다. 기간은 접수 시각(`created_at`) 기준이고 `to`는 오늘, `from`은 오늘을 포함한 시작일입니다. 응답은 `{days, from, to, generatedAt, total, previousTotal, byType, daily, status, avgResolveMinutes, oldestPendingAt, staleCount, byAdmin, members, resolveTimes, heatmap}`입니다.
- `total`은 취소된 문의를 포함한 접수 수이고 `byType`의 `count` 합, `status`의 `pending + resolved + cancelled`, `daily`의 날짜별 합의 합과 같습니다. `previousTotal`은 바로 앞의 같은 길이 기간입니다.
- `byType`은 5개 유형(`ACCOUNT`, `PLACE`, `CONTENT`, `PAYMENT`, `OTHER`)을 모두 보내고 0건도 포함합니다. 유형마다 `{type, count, previousCount, resolved, pending, cancelled, avgResolveMinutes}`이고 `count = resolved + pending + cancelled`입니다. `previousCount`는 앞 기간의 같은 유형 접수 수이고 합이 `previousTotal`과 같습니다. `avgResolveMinutes`는 그 유형의 처리 완료 평균(분)이며 없으면 `null`입니다. `daily`는 기간의 모든 날짜를 보내며 문의가 없는 날은 `byType`이 빈 객체입니다.
- `avgResolveMinutes`는 기간 안에 접수되어 처리 완료된 문의의 `processed_at - created_at` 평균(분)이고 없으면 `null`입니다. 취소된 문의는 제외합니다.
- `oldestPendingAt`은 기간과 관계없이 지금 접수 중인 문의 중 가장 오래된 접수 시각이고 없으면 `null`입니다. `staleCount`는 지금 접수 중이면서 접수 후 3일이 지난 문의 수입니다(임시 기준, 기간과 관계없음).
- `byAdmin`은 이 기간에 접수되어 처리 완료된 문의를 처리한 관리자별로 센 값이고 `resolved` 합은 `status.resolved`와 같습니다. 관리자 계정을 찾을 수 없으면 `adminName`은 `null`입니다.
- `resolveTimes`는 `{within1h, within1d, within3d, over3d}`입니다. 기간 안에 접수되어 처리 완료된 문의를 처리 시각에서 접수 시각을 뺀 시간으로 나눕니다. 경계는 1시간 이하, 1시간 초과 24시간 이하, 24시간 초과 72시간 이하, 72시간 초과이고 네 값의 합은 `status.resolved`와 같습니다.
- `heatmap`은 한국 시간 기준 월요일부터 일요일까지 7행, 0시부터 23시까지 24열의 접수 건수입니다. 취소된 문의도 포함하며 전체 합은 `total`과 같습니다.
- `members`는 `{inquirers, repeat}`입니다. 기간 안에 문의한 서로 다른 회원 수와 그중 두 번 이상 문의한 회원 수이고, 취소한 문의도 셉니다. `repeat <= inquirers <= total`이며 회원 식별 정보는 응답에 넣지 않습니다.
- 문의 내용(`content`)은 집계에도 응답에도 넣지 않습니다. 화면의 탈퇴 사유는 기존 `GET /admin/stats/withdrawals`를 따로 불러 함께 보여 줍니다.

### 5.31 주소로 위치 찾기 (#629)

내 장소를 지도에서 직접 지정할 때(게시물 장소 · 장소 직접 추가 · 링크 가져오기 위치 바로잡기) 주소를 검색해 그 위치로 지도를 옮깁니다. 행정안전부 도로명주소 API(검색 + 좌표제공)를 서버가 부릅니다. 카카오 · 네이버 지오코딩은 결과 저장 제한 때문에 쓰지 않습니다(5.18과 같음). 모두 로그인이 필요합니다.

| 기능 | Method · 경로 | 성공 응답 |
| --- | --- | --- |
| 주소 검색 | `GET /addresses/search?q=` | 200 `{ addresses: AddressDto[], totalCount }`. 최대 10건 |
| 위치 | `GET /addresses/{addressId}/location` | 200 `{ lat, lng }` (WGS84, 건물 기준) |

- `AddressDto`: `{ id, roadAddress, jibunAddress, buildingName, zipCode }`. `id`는 위치를 받을 때 그대로 넘기는 값이고 화면은 해석하지 않습니다. `roadAddress`는 참고항목(괄호 안 동 이름)을 뺀 도로명주소, `buildingName`은 없으면 null입니다.
- 검색 대상은 도로명 · 지번 주소와 건물 이름입니다. 가게 이름은 찾지 않습니다(장소 이름은 `/places/search`, 5.20).
- `q`는 앞뒤 공백과 API가 받지 않는 특수문자(`%` `=` `<` `>` `[` `]`)를 빼고 2자 미만이면 부르지 않고 `{ addresses: [], totalCount: 0 }`입니다. 그 밖에 검색어 형식 때문에 거절된 경우도 빈 결과입니다.
- `totalCount`가 `addresses` 수보다 많으면 화면은 더 자세히 입력하라고 안내합니다.
- 위치는 건물 기준(출입구 등)이라 실제 위치와 조금 다를 수 있습니다. **화면은 지도를 이 위치로 옮기기만 하고, 사용자가 핀을 맞춘 뒤 확정합니다.** 좌표제공 API는 짧은 시간에 많이 부르면 막히므로, 사용자가 고른 1건만 부릅니다.
- 오류: 400 `ADDRESS_QUERY_TOO_BROAD`(시도 이름만 넣음 · 결과가 너무 많음), 404 `ADDRESS_LOCATION_NOT_FOUND`(좌표가 없거나 하나로 정해지지 않음, 형식이 틀린 `addressId`), 503 `ADDRESS_SEARCH_UNAVAILABLE`(승인키가 없거나 API 호출 · 좌표 변환 실패). 어느 경우든 지도를 움직여 지정하는 방법은 그대로 씁니다.

### 5.32 지도 대표 장소

내 지도를 축소했을 때(줌 12~16) 숫자 묶음 대신 보여 줄 `SYSTEM` 장소를 화면 격자 칸마다 몇 곳씩 돌려줍니다. 로그인이 필요합니다. 기존 `GET /places`(범위 · 묶음 · 목록)의 계약은 그대로입니다.

| 기능 | Method · 경로 | 성공 응답 |
| --- | --- | --- |
| 대표 장소 | `GET /places/representatives?bbox=서,남,동,북&zoom=&category=` | 200 `{ cells: [{ places: [{ id, name, address, lat, lng, category, tier }] }] }` |

- `bbox`와 `zoom`(11~21 정수, `GET /places`의 `zoom`과 같은 뜻)은 필수, `category`는 선택입니다. 없거나 형식 · 범위가 틀리면 400 `INVALID_INPUT`, 한 변이 16km를 넘으면 400 `BOUNDS_TOO_LARGE`입니다.
- `cells`는 장소가 있는 칸만 담고, `places`는 그 칸의 후보 최대 5곳을 **먼저 보여 줄 순서대로** 담습니다. 칸은 `GET /places?zoom=`의 묶음과 같은 격자(줌마다 화면에서 약 91px)입니다. `bbox`에 걸친 칸은 `bbox` 밖 부분까지 보고 고르므로 `bbox` 바로 바깥의 장소가 들어올 수 있습니다. 같은 칸의 결과는 지도를 옮겨도 같습니다.
- 공개 · 활성 `SYSTEM` 장소만이고, 로그인한 회원이 저장한 장소는 뺍니다. 게시물 장소는 빼지 않습니다(게시물 공개 범위는 feed가 판단). 화면이 게시물 핀으로 그리는 장소를 후보에서 뺍니다.
- `tier`는 서비스가 정한 중요도 등급이고 작을수록 먼저입니다. **지금은 모두 1**입니다. 같은 등급 안의 순서는 장소 id(무작위 UUID) 순인데, 누가 언제 보든 같은 장소가 나오게 하는 고정값일 뿐 **인기나 중요도가 아닙니다.**
- 화면 규칙(칸마다 한 곳, 보이던 장소 유지)은 `frontend_blueprint.md` 9.2에 있습니다.

**남은 과제**

- 카테고리 등급: `SHOP`에 편의점 · 약국부터 의류 · 기념품점까지 섞여 있고 원천 업종이 정식 열로 없어(`places.description`의 자유 글로만 남음) 등급을 나눌 수 없습니다. 업종 정보를 데이터 적재에서 갖춘 뒤 정합니다. 가게 이름의 낱말로 나누지 않습니다. 확대해야 나오는 카테고리를 두면 그 등급을 기존 등급 뒤에 두어야 확대할 때 보이던 장소가 유지됩니다.
- 줌 17 이상 목록(`cluster=false`)은 이름순 500곳까지라, 빽빽한 곳에서는 일부 장소가 지도에 나오지 않습니다. 줌 16에서 보이던 대표가 확대하면 사라지는 경우도 있습니다.
- 줌 12~16에서 대표와 같은 건물에 있는 다른 장소를 보는 방법이 없습니다(확대해야 보임).
- 대표 순서가 장소 id에 묶여 있어 인기 · 중요도와 관계없고, 장소를 다시 적재해 id가 새로 생기면 대표도 바뀝니다. 저장 · 방문 · 게시물 같은 실제 활동으로 중요도를 매기는 방법은 정하지 않았습니다.
- 장소가 아주 많은 지역의 공간 조회 성능은 합성 데이터로만 쟀습니다(`backend/scripts/map-eval`). 운영 규모의 데이터로 다시 재야 합니다.
- 네이버 기본 지도의 이름표와 겹치는 것을 막지 못합니다(SDK가 위치를 알려 주지 않음).
- 저장 장소 핀과 게시물 핀끼리 겹치는 것은 처리하지 않습니다. 겹침 처리는 `SYSTEM` 장소만 양보합니다.
- 화면 전체 마커 수의 상한은 두지 않고, 화면에서 줌마다 정한 최소 간격으로 밀도를 조절합니다(`frontend_blueprint.md` 9.2).
- 여러 장소를 담아 여는 지도(컬렉션 상세 등)는 폭이 좁으면 핀이 화면 밖에 있을 수 있습니다. `NaverMapView`가 지도의 `init` 전에 `fitBounds`를 불러 줌이 정수로 올림되기 때문입니다.
- 장소 직접 추가의 ‘주소로 찾기’에서 고른 주소까지 지도가 가지 못하고 멈출 때가 있습니다. 위 안내 글의 줄 수가 바뀌어 지도 높이가 변하면 이동(`morph`)이 끊깁니다.
- `/places/new`의 묶음은 좌표가 200곳 이하면 좌표별, 넘으면 격자라, 지도를 옮기다 200곳을 넘나들면 묶는 방식이 바뀝니다. 격자의 칸 크기는 같은 줌에서 바뀌지 않습니다.
- `MyMapView.tsx`(약 700줄)가 조회 · 고르기 · 배치 · 선택 · 시트를 함께 맡고 컴포넌트 테스트가 없습니다. 책임을 나누고 테스트를 붙여야 합니다.
- `mapControls.ts`가 지도 버튼의 위치를 숫자로 다시 적어 두어, 버튼을 옮기면 함께 바꿔야 합니다.

## 6. 용어 대응표

같은 개념이 화면·URL·DB·코드에서 다른 이름을 쓰는 경우가 있어 한곳에 정리합니다.

| 개념 | API 경로 | DB 테이블 | 백엔드 모듈 | 프론트 |
| --- | --- | --- | --- | --- |
| 게시물 | `/feeds` | `feeds`, `feed_photos`, `feed_notes`, `feed_places` | `feed` | `entities/feed` |
| 댓글 · 좋아요 · 북마크 | `/feeds/{feedId}/comments`, `/likes`, `/bookmarks` | `comments`, `feed_likes`, `comment_likes`, `feed_bookmarks` | `feed` | `features/like-feed` 등 |
| 장소 | `/places` | `places` (+ 영업시간·외부 참조) | `place` | `entities/place` |
| 저장 장소 (찜) | `/saved-places` | `saved_places` | `savedplace` | `entities/place` (`SavedPlace`) |
| 컬렉션 · 유료 컬렉션 구매 | `/collections`, `/me/purchases` | `collections`, `collection_*` | `collection` | `entities/collection` |
| 일정 | `/plans` | `plans`, `plan_items`, `plan_item_reservations` | `plan` | `entities/plan` |
| AI 링크 가져오기 | `/place-imports` | `import_jobs`, `import_extraction_runs` | `placeimport` | `app/(main)/import/_api` |
| DM | `/conversations`, `/ws`(실제 `/api/v1/ws`) | `conversations`, `conversation_members`, `messages` | `conversation` | `/messages` 라우트 |
| 크리에이터 · 정산 | `/creators`, `/me/creator/**` | `creators`, `creator_*` | `creator`, `settlement` | |
| 결제 · 환불 | `/payments`, `/purchases/{id}/refunds` | `payments`, `refunds` | `payment` | |
| 약관 현황 | `/admin/terms` | `terms`, `user_terms_agreements` | `terms` | `admin/notices` |
| 유입, 재방문 | `/admin/stats/inflow`, `/admin/stats/retention` | `daily_visits` | `analytics` | `admin/analytics` |
| VOC 분석 | `/admin/stats/inquiries` | `user_inquiries`, `admins` | `inquiry` | `admin/analytics/voc` |
| 회사 매출 | `/admin/sales` | `collection_purchases` | `collection`, `settlement` | `admin/sales` |
| 운영 상태 | `/admin/system-status` | (없음) | `monitoring` | `admin/status` |

**회원의 아이디와 이름**

| 화면 용어 | API · 코드 | DB | 규칙 | 보이는 곳 |
| --- | --- | --- | --- | --- |
| **아이디** | `username` | `users.username` | 영문, 중복 불가, 프로필 주소 | 회원 화면 전체(피드 · 게시물 · 댓글 · 메시지 · 알림 · 검색 · 팔로우 목록 · 컬렉션 · 프로필 상단) |
| **이름** | `name` | `users.display_name` | 한글 가능, 중복 가능, 없을 수 있음 | **프로필의 소개 위에만** |
| (표시 이름) | `nickname` | (서버 계산: 이름 ?? 아이디) | | 관리자 화면만 |

- 예전 문서 · 코드에서는 아이디를 "닉네임"이라고 불렀습니다. 화면 · 문서는 "아이디"로 통일했고, 코드 이름(`NicknameStep`, `entities/user/nickname.ts` 등)은 그대로 둡니다(이 경우 `nickname` = 아이디 규칙).

---

## 7. 보류 범위

API 명세서에서 **'보류'**로 표시한 기능입니다. 프론트·백엔드 모두 지금 만들지 않습니다.

| 기능 | API | 관련 테이블 |
| --- | --- | --- |
| 태그 (검색·인기·태그별 게시물/장소·내 태그 통계) | `/api/v1/tags/**`, `GET /api/v1/me/tag-stats` | `tags`, `feed_tags`, `place_tags`, `user_tag_stats` |
| AI 일정 추천 | `POST /api/v1/plans/recommendations` | — |
| 일정 자동 점검 | — | 부록 A.7 |

보류를 풀 때는 명세서의 상태를 먼저 바꾸고, 백엔드 모듈 위치는 [backend_blueprint.md](backend_blueprint.md) 부록 A를 따릅니다.

> **예외:** 개인 태그(`/tags`, 장소별 태그 편집)는 프론트 화면과 mock만 먼저 만들어 두었습니다. 명세서 상태는 바뀌지 않았으므로 백엔드는 계속 보류이고, API 경로도 mock 기준(`/api/me/tags`)입니다.
>
> 디바이스 등록·삭제(푸시 토큰, `user_devices`)는 #383에서 보류를 풀었습니다(5.21).

---

## 부록 A. 기능 정리

> 아래 API 경로는 프론트 mock 기준으로 적은 것입니다. 실제 계약은 5장과 API 명세서를 따릅니다.

기획서 7장의 출시 단계 기준입니다. **[껍데기]** 표시는 지금 프론트 기본 틀 단계에서 화면과 mock 데이터로 먼저 만들 대상입니다.


### 5.15 그룹 채팅방 대표 사진 (선택)

그룹 채팅방에는 대표 사진을 **넣지 않아도 됩니다.** 없으면 화면이 참여자 얼굴(나를 뺀 두 명)을 보여 줍니다. 채팅 사진처럼 참여자만 봐야 하므로 비공개 저장소에 두고 서명된 주소로 엽니다(5.10).

| 할 일 | 요청 | 응답 · 오류 |
| --- | --- | --- |
| 사진 올리기 | `POST /media/presigned { …, purpose: "GROUP_IMAGE" }` → 저장소 PUT → `confirm` (5.10과 같음, `url`은 null) | 5.10과 같음 |
| 만들면서 넣기 | `POST /conversations/group { title, usernames, imageMediaId? }` (`imageMediaId`는 문자열, 선택) | 201 `ConversationDto` |
| 바꾸기 | `PUT /conversations/{id}/image { mediaId }` (멤버 누구나) | 200 `ConversationDto`. 1:1이면 400 `NOT_A_GROUP` |
| 빼기 | `DELETE /conversations/{id}/image` (멤버 누구나, 없으면 그대로) | 200 `ConversationDto` |
| 보기 | `GET /conversations/{id}/image` | 참여 중이면 302 서명된 저장소 주소(메시지 사진과 같은 캐시). 사진이 없으면 404 `GROUP_IMAGE_NOT_FOUND`, 참여 중이 아니면 404 `CONVERSATION_NOT_FOUND` |

- **`ConversationDto.imageUrl`:** `/api/v1/conversations/{id}/image?v={사진 id}`. 사진이 바뀌면 주소도 바뀌어 브라우저가 이전 사진을 캐시에서 쓰지 않습니다. 사진이 없거나 1:1이면 `null`입니다.
- **사진 오류(만들기 · 바꾸기):** 내가 올린 사진이 아니거나 없음 404 `MEDIA_NOT_FOUND`, 업로드 확인 전 400 `MEDIA_NOT_UPLOADED`, 실패한 사진 409 `MEDIA_UPLOAD_FAILED`, 채팅 · 게시물용 사진 400 `MEDIA_PURPOSE_MISMATCH`.
- **안내 메시지:** 바꾸면 `IMAGE_CHANGED`("A님이 채팅방 사진을 바꿨어요"), 빼면 `IMAGE_REMOVED`("A님이 채팅방 사진을 지웠어요"). 같은 사진을 다시 넣거나 없는데 빼면 안내가 없습니다. 만들면서 넣을 때는 `CREATED`만 남습니다.
### A.1 인증·프로필 (1차 MVP)
- [껍데기] 로그인 · 회원가입 / 로그아웃: 카카오 · Google 소셜 로그인만 지원하고, 로그인과 회원가입을 한 화면(`/login`)으로 합침
  - 기존 회원이면 바로 피드로, 처음이면 온보딩(`/signup`): 아이디 → 프로필 사진(소셜 사진 · 기본 이미지 · 앨범에서 고르기, 5.23) · 이름(선택, 건너뛰기) → 관심사(아래, #595) → 약관 동의. 비밀번호 · 전화번호는 받지 않음
  - 아이디(`users.username`): 영문으로 시작하는 3~20자(영문 소문자 · 숫자 · `_` · `.`), 중복 불가, 대소문자 무시. 프로필 주소(`/users/{아이디}`)로 쓰이고, 회원 화면에는 아이디만 보임
  - 이름(`users.display_name`): 20자까지, 한글 가능, 중복 가능, 비우면 null. **프로필의 소개 위에만** 보임. API의 표시 이름(`nickname` = 이름 ?? 아이디)은 관리자 화면에서만 씀
  - 소셜 로그인 실패 · 가입 세션 만료 · 세션 만료는 `/login?error={코드}`로 돌아와 사유를 보여 줌 (`OAUTH_CANCELLED` · `OAUTH_FAILED` · `SIGNUP_SESSION_EXPIRED` · `SESSION_EXPIRED` · `ACCOUNT_UNAVAILABLE` · `EMAIL_ALREADY_REGISTERED&provider=` 그 이메일로 가입한 수단)
  - API (`/api/v1` 아래, mock도 같음): `GET /auth/oauth2/authorization/{provider}`(페이지 이동) · `GET·POST·DELETE /auth/signup`(가입 세션 조회 · 완료 `{ username, name, useSocialProfileImage, agreedTerms, interests }` · 그만두기) · `GET /auth/username-availability?username=` · `POST /auth/refresh` · `POST /auth/logout`(이 기기만) · `POST /auth/logout-all`(모든 기기, 아래)
  - 모든 기기에서 로그아웃(#554): 설정 메뉴 아래 '모든 기기에서 로그아웃' → 확인 창 → `POST /auth/logout-all` → 204, 이 회원의 Refresh Token을 모두 폐기하고 이 기기의 쿠키를 지움 → 시작 화면으로. 로그인 필요(401), CSRF 대상(403). 다른 기기는 다음 재발급부터 401이고, 이미 받은 Access Token은 만료(최대 15분)까지 남음. 확인 창에도 "다른 기기는 최대 15분 안에 로그아웃"이라고 적음. 기기 목록 · 기기별 로그아웃은 나중에(family별 마지막 사용 시각 · 기기 정보 저장 필요)
  - 오류 코드: `SIGNUP_SESSION_EXPIRED`(401) · `ALREADY_REGISTERED`(409) · `USERNAME_TAKEN`(409) · `INVALID_USERNAME` · `INVALID_NAME` · `REQUIRED_TERMS_NOT_AGREED` · `INVALID_INTEREST` · `INTEREST_COUNT_OUT_OF_RANGE`(400)
  - **관심사 (#595):** 피드 추천에 쓸 취향. 서버가 정한 27개 태그를 4묶음으로 나눔: 장소 취향 `PLACE`(10개, **1~3개 필수**, 장소 카테고리와 짝) · 분위기 `MOOD`(8) · 누구와 `COMPANION`(5) · 코스 스타일 `COURSE_STYLE`(4)(선택, 각 3개까지). 선택 묶음은 지금 저장만 함
    - `GET /interests`(로그인 불필요) → `{ groups: [{ group, min, max, items: [{ code, label, category }] }] }`. 묶음 · 태그 순서대로 그리고, 개수 규칙도 이 값을 씀(서버만 고쳐 바꿀 수 있게). `category`는 `PLACE`만 값이 있고 나머지는 null. 아이콘은 화면이 코드로 붙임(lucide, 모르는 코드는 기본 태그 아이콘)
    - `GET /me/interests` → `{ interests: [코드] }`(목록 순서, 고른 적 없는 기존 회원은 `[]`) · `PUT /me/interests` `{ interests }` → 통째로 바꾼 값. 가입의 `interests`도 같은 규칙
    - 모르는 코드 · 문자열 아님 · 중복은 400 `INVALID_INTEREST`, 묶음별 개수 밖(빠짐 · null · 장소 취향 0개 포함)은 400 `INTEREST_COUNT_OUT_OF_RANGE`. 실패하면 아무것도 바꾸지 않음(가입이면 회원도 남지 않음)
    - 기존 회원에게 고르는 화면을 강제하지 않음. 추천(아직 만들지 않음)은 관심사로 거르지 않고 맞는 글의 순서만 올리며, 모자라면 인기순으로 채움. 탈퇴 익명화 때 관심사를 지움
  - 전화번호 인증 · 본인확인은 지금 만들지 않음 (나중에 온보딩 단계로 추가할 수 있게 단계 목록을 분리해 둠)
- [껍데기] 로그인 수단 관리(`/settings/login-methods`): 카카오 · Google 연결 · 해제. 가입할 때 사용한 수단은 '가입한 수단' 배지를 달고 해제 버튼을 보여 주지 않음
  - API: `GET /me/social-accounts` → `[{ provider, email, connectedAt, canUnlink }]`(연결한 순서, 해제 가능 여부는 서버가 정함) · `POST /me/social-accounts/{provider}` → `{ authorizationUrl }` · `DELETE /me/social-accounts/{provider}` (가입 수단이면 409 `SIGNUP_METHOD_CANNOT_BE_UNLINKED`, 연결 안 됨 404 `SOCIAL_ACCOUNT_NOT_LINKED`)
  - 연결 결과는 `/settings/login-methods?linked={provider}` 또는 `?error=SOCIAL_ACCOUNT_ALREADY_LINKED | PROVIDER_ALREADY_LINKED | EMAIL_ALREADY_REGISTERED | ACCOUNT_UNAVAILABLE | LINK_EXPIRED | OAUTH_CANCELLED | OAUTH_FAILED`
- 약관 전문(`/terms/{service|privacy|marketing}`, 로그인 없이) · 약관 및 동의 관리(`/settings/agreements`): 필수 약관(서비스 이용약관 · 개인정보)은 철회할 수 없고 해지는 탈퇴로만, 선택 약관(마케팅)만 동의 · 철회
  - 약관 본문은 버전마다 DB(`terms_sections`)에 두므로 회원이 동의한 버전의 내용이 그대로 남음. 문구를 바꾸면 새 버전을 추가하고 고치지 않음
  - API: `GET /terms/{type}` → `{ type, title, required, version, effectiveDate, sections: [{ heading, body }] }`(지금 시행 중인 버전, 없으면 404 `TERMS_NOT_FOUND`) · `GET /me/agreements` → `[{ type, title, required, version, agreed, agreedAt }]`(동의했으면 동의한 버전과 그 버전의 제목) · `PATCH /me/agreements` `{ type, agreed }` → 바뀐 목록 (필수 약관이면 400 `REQUIRED_TERMS_CANNOT_BE_REVOKED`, 모르는 종류 400 `UNKNOWN_TERMS`, `agreed`가 true · false가 아니면(빠짐 · 숫자 · 문자열) 400 `INVALID_INPUT`)
  - 철회는 동의 기록을 지우지 않고 철회 시각만 남김. 같은 상태를 다시 보내거나 동시에 보내도 동의 기록은 하나
- 약관 새 버전 재동의(`/terms/consent`, 로그인 필요): 새 버전마다 '재동의 필요' 여부를 정함. 필요한 버전이 시행되면 예전 동의를 인정하지 않음
  - 필수 약관: 동의할 때까지 서비스를 쓸 수 없음. 서버가 동의 · 로그아웃 · 탈퇴 외의 요청을 403 `TERMS_RECONSENT_REQUIRED`로 막고, 프론트는 이 오류를 받으면 `/terms/consent`로 이동
  - 선택 약관(마케팅): 예전에 동의했던 회원에게만 다시 묻고, 거절해도 서비스는 그대로. 거절하면 예전 동의를 철회해 다시 묻지 않음
  - 로그인 직후 동의 받을 약관이 있으면 `/feed` 대신 `/terms/consent`로 이동
  - API: `GET /me/agreements/pending` → `[{ type, title, required, version }]`(지금 시행 중인 버전, 없으면 빈 배열) · `POST /me/agreements` `{ agreedTerms: ["SERVICE", "PRIVACY"] }` → 바뀐 동의 목록(`GET /me/agreements`와 같은 모양). 동의 받을 필수 약관이 빠지면 400 `REQUIRED_TERMS_NOT_AGREED`, 모르는 종류 400 `UNKNOWN_TERMS`
- 푸시 알림 설정(`/settings/notifications`): 푸시 전체 켜기, 좋아요 · 댓글 · 새 팔로워 · 메시지 · 일정 알림. 푸시를 보낼 때 이 값을 확인함(5.21)
  - API: `GET /me/notification-settings` → `{ pushEnabled, items: { like, comment, follow, message, planReminder }, planReminderTime: { day, hour } }`(저장한 적이 없으면 기본값: 모두 켬, 일정 알림은 전날 20시) · `PUT /me/notification-settings` 같은 모양 전체 → 저장한 값. 항목이 빠지거나 true · false가 아니면 400 `INVALID_INPUT`
  - 일정 알림 시각(#479): `day`는 `DAY_BEFORE`(방문할 날의 전날) · `SAME_DAY`(당일), `hour`는 6~23 정수(한국 시간 정각). 틀리면 400 `INVALID_INPUT`. PUT에서 `planReminderTime`을 빼면 저장된 시각을 그대로 둡니다(이전 화면 호환)
  - 방해 금지 시간은 넣지 않음. 껍데기 화면에만 있던 항목이고 요구사항에 없음(푸시 발송 #383에서도 넣지 않음)
  - **이벤트 · 혜택(마케팅 수신)은 이 API에 없음.** 마케팅 정보 수신 동의 그 자체라 동의 · 철회 일시를 남기는 약관 동의 기록이 하나뿐인 기준이고, 화면의 스위치는 `PATCH /me/agreements { type: "MARKETING" }`를 부름 (#100)
- 기본 공개 범위(`/settings/visibility`, #482): 새 게시물 · 새 컬렉션의 공개 범위 처음 값을 따로 고름(전체 공개 · 팔로워 공개 · 비공개). 새 게시물 · 컬렉션 화면(장소 저장 중 바로 만드는 컬렉션 포함)이 이 값으로 시작하고, 만들 때마다 바꿀 수 있음
  - API: `GET /me/default-visibility` → `{ post, collection }`(저장한 적이 없으면 `post` = `PUBLIC`, `collection` = `PRIVATE`. 이 설정 전의 화면 동작과 같음) · `PUT /me/default-visibility` 같은 모양 전체 → 저장한 값. 값이 빠지거나 `PUBLIC` · `FOLLOWERS` · `PRIVATE`가 아니면(소문자 · 숫자 포함) 400 `INVALID_INPUT`
  - 서버는 값만 저장함. 만들기 요청(`POST /feeds` · `POST /collections`)은 지금처럼 공개 범위를 직접 보냄. 유료 컬렉션은 전체 공개만 되는 규칙(5.22)이 그대로 우선함
- 위치 권한(`/settings/location`, #482): 프론트만. 브라우저 위치 권한 상태(허용 · 거부 · 아직 안 물음)와 쓰는 곳(지도의 내 위치), 권한 요청, 거부했을 때 브라우저에서 바꾸는 방법을 보여 주고, '지도를 열 때 내 위치로 이동'을 이 기기에 저장해 켜고 끔. 끄면 '내 위치' 버튼을 누를 때만 위치를 읽음. 위치는 서버에 보내거나 저장하지 않음
- [껍데기] 회원 탈퇴(`/settings/withdraw`) · 탈퇴 취소(`/account/restore`): 백엔드(user · auth · feed)와 화면(탈퇴 신청 · 탈퇴 취소) 연결 완료 (#103, 자세한 내용 `backend_blueprint.md` '회원 탈퇴 결정' · '회원 탈퇴 구현')
  - 탈퇴하면 바로 로그아웃되고 30일 유예. 유예 기간에 같은 소셜 계정으로 로그인하면 탈퇴를 취소할 수 있음. 30일 뒤 이름 · 이메일 · 사진 · 소셜 연결을 지워 익명화하고, 아이디는 다른 사람이 다시 쓸 수 있게 풂
  - 게시물은 유예 기간에 숨기고(작성자 상태로 조회에서 제외) 익명화할 때 삭제. 댓글은 남기고 작성자를 "탈퇴한 사용자"로 표시
  - 익명화한 뒤에는 같은 소셜 계정으로 새로 가입할 수 있음. 카카오 · Google 쪽 '연결된 앱'은 회원이 직접 끊음
  - 탈퇴 사유는 회원과 연결하지 않고 저장. 결제 · 정산 안내는 그 기능을 만들 때 추가
  - API: `POST /me/withdrawal` `{ reason, detail }` → 204, 모든 기기에서 로그아웃(쿠키 삭제). `reason`은 `RARELY_USED` · `MISSING_FEATURE` · `PRIVACY` · `OTHER_SERVICE` · `ETC`(ETC는 `detail` 필수, 300자까지). 400 `INVALID_WITHDRAWAL_REASON`, 401(비ACTIVE 계정 인증 거절), 409 `WITHDRAWAL_NOT_ALLOWED`(인증 후 요청 중 상태 변경 등 도메인 거절)
  - 탈퇴 취소: 유예 중 소셜 로그인하면 로그인 세션 대신 탈퇴 취소 쿠키(10분)를 받고 `/account/restore`로 이동. `GET /auth/withdrawal` → `{ username, requestedAt, anonymizeAt }` · `POST /auth/withdrawal/cancel` → `{ username }` + 세션 쿠키 · `DELETE /auth/withdrawal` → 204(그만두기). 쿠키가 없거나 만료면 401 `RESTORE_SESSION_EXPIRED`(로그인 화면으로), 30일이 지났으면 409 `WITHDRAWAL_NOT_CANCELLABLE`(로그인은 `/login?error=ACCOUNT_UNAVAILABLE`)
- [껍데기] 프로필 페이지: 게시물 · 컬렉션 · 방문 탭 (본인 프로필에는 일정 · 북마크 탭 추가)
  - 방문: 그 사용자가 게시물에 연결한 장소를 기록(목록) ↔ 지도로 전환해서 봄 (`GET /api/users/:username/posts`, `GET /api/users/:username/places`, 내가 볼 수 있는 게시물만). 저장한 장소 전체를 다루는 ‘내 지도’와 별개
  - 일정: 곧 떠나는 하루 + 지난 일정(방문 기록). 본인만 조회. `/plans`는 내 프로필 일정 탭으로 이동
- [껍데기] DM (1:1 메시지): 대화 목록(`/messages`, 대화 · 사람 검색) · 대화방(`/messages/[conversationId]`), 게시물 · 장소 공유 카드, 입력창 + 버튼으로 사진 · 장소 첨부, 프로필의 ‘메시지’ 버튼이나 검색으로 시작
  - API (`/api/v1` 아래): `GET /conversations`, `GET /conversations/unread-count`(하단바 배지), 열기 `POST /conversations/direct` · `POST /conversations/group`, `GET /conversations/{id}`, 메시지 내역 커서 페이지 `GET /conversations/{id}/messages`(`{ items, nextCursor }`, 공유한 사진 · 장소만 `attachment=IMAGE|PLACE`), 읽음 `PATCH /conversations/{id}/read`(조회만으로는 읽지 않음). 보내기 · 새 메시지 · 읽음은 STOMP(5.9). 경로 · 형식은 [backend_blueprint.md](backend_blueprint.md) 3장 conversation
  - **백엔드 연동 완료:** 1:1(#188 · #190 · #192), 그룹(#201 · #202), 읽음 표시(#217), 첨부 사진(5.10) · 장소(5.12) · 게시물(5.13), 차단(5.14), 그룹 대표 사진(5.15). 폴링은 없앴고, mock도 같은 계약 · 최소 STOMP로 동작합니다
  - 그룹 채팅: 방장 없음, 멤버 누구나 이름 · 사진 변경 · 초대, 내보내기 없음, 나 포함 3~10명, 초대된 사람도 이전 대화 전부, 만들기 · 초대 · 나가기 · 이름 · 사진 변경 안내 메시지. 같은 `/conversations` 자원이고 DM 목록 · 대화방 화면을 함께 씀
  - 사람 검색(`GET /search?type=user`, 5.20): 백엔드(#367) · 프론트 연결(#372) 완료. 대화 상대 찾기도 `BACKEND_URL`이면 실제 백엔드로 갑니다
  - 장소 첨부에서 고르는 장소 검색(`/places/search`)은 백엔드 연결됨(#430). 장소 상세와 같이 `MEMBER_MAP_BACKEND=1`일 때만 백엔드로 갑니다
- 팔로우 / 언팔로우(#234), 팔로워·팔로잉 목록(#358, `GET /users/{username}/followers` · `/following`, 최근 팔로우순, 정상 회원 · 차단 사이가 아닌 회원만, 상대만 나를 차단했으면 404 · 내가 차단했으면 빈 목록)
- 프로필 편집: 아이디(바꾸면 프로필 주소도 바뀜) · 이름 · 소개 · 활동 지역 (`PATCH /me` `{ username, name, bio, region }`, 보낸 항목만 변경). 사진은 고르는 즉시 올리고 바꿈(`PUT · DELETE /me/profile-image`, 5.23)
  - 아이디는 14일에 한 번만 바꿀 수 있음(가입 후 첫 변경은 바로). 아직 바꿀 수 없으면 입력칸을 잠그고 `usernameChangeableAt`으로 다음 변경 가능 날짜를 보여 줌. 지금과 같은 아이디를 보내는 것은 변경으로 치지 않음

### A.2 위치 기반 소셜 피드 (1차 MVP)
- [껍데기] 팔로잉 피드 (무한 스크롤) · 위에서 당겨서 새로고침 · 피드에서 하단바 홈을 다시 누르면 맨 위로 + 새로고침. 목록 · 지도 전환은 `?view=map`에 남겨 홈 버튼은 언제나 피드 목록으로
- 추천 탭(`GET /feeds?tab=recommended`, #602): 내 장소 취향(가입 관심사 `PLACE` 묶음, 5.1 로그인 · 회원가입 항목)에 맞는 글과 나머지 글을 **3 : 2로 섞어** 보여 줌. 한 페이지 20개면 취향 12 · 탐색 8이고, 취향 글이 모자라면 나머지로 채움. 취향을 고른 적 없으면(기존 회원) 지금처럼 최신순. 줄기마다 최신순이고 점수 정렬은 없음
  - `nextCursor`는 알아보기 어려운 문자열이고 다음 요청의 `cursor`로 그대로 보냄. 형식이 틀리면 400 `INVALID_CURSOR`. 모양이 이전과 달라졌지만(줄기 두 개 위치), 이전 형식의 cursor도 받음
  - 지도 탭 추천(`/feeds/places`) · 같은 작성자 연속 노출 제한 · 인기 가중 · 이미 본 글 빼기는 후속
- [껍데기] 피드 지도: 지금 탭(팔로잉 · 추천)과 같은 기준의 게시물 장소를 지도에 표시하고, 지도 화면에 보이는 지역의 게시물을 아래 목록에 모두 표시 (`GET /api/feed/places?tab=`)
- [껍데기] 게시물 작성: 사진 업로드 + 후기 + **장소 태그(필수 요소)**
- [껍데기] 게시물 공개 범위: 공개 / 팔로워 공개 / 비공개
- [껍데기] 좋아요 · 댓글
- [껍데기] 게시물에서 장소 상세 보기
- [껍데기] **게시물의 장소를 내 지도에 바로 저장** (찜 버튼 → 컬렉션 선택 바텀시트)
- 광고·협찬 콘텐츠 표시 배지, 신고

### A.3 나만의 지도와 장소 컬렉션
- [껍데기] 장소 검색 및 저장 (1차)
- [껍데기] 저장한 장소를 개인 지도에 핀으로 표시 (1차)
- [껍데기] 내 지도는 일반 지도처럼 주변 장소를 함께 보여 주고, 저장한 곳만 초록 핀으로 구분 (`GET /api/places?bbox=서,남,동,북`). 저장하지 않은 장소를 누르면 바로 찜콩
  - 장소를 직접 지정하는 지도(`/places/new`)는 주변 장소가 많으면 숫자 원으로 묶음. 누르면 그 범위로 확대하고, 같은 건물처럼 확대해도 나뉘지 않으면 장소 목록을 보여 줌 (묶음 `GET /api/places?bbox=…&zoom=…`, 목록 `GET /api/places?bbox=…&cluster=false`)
  - 출처가 `SYSTEM`인 장소는 줌 12~16에서 격자 칸마다 실제 장소 한 곳(`GET /api/places/representatives?bbox=…&zoom=…`, 5.32), 17 이상에서 전부 낱개로 보여 줌(`GET /api/places?bbox=…&system=true&excludeSaved=true&cluster=false`). 줌 12~16에는 숫자 원 · 건물 개수 배지가 없음. 표시 범위가 `ALL`일 때만
  - 같은 장소(id)는 내 저장 핀 → 게시물 핀 → SYSTEM 핀 순서로 한 번만 그림. 저장 · 게시물 핀으로 그리는 장소는 SYSTEM 대표에서도 빼고 그 칸의 다음 후보를 보여 줌
  - 검색에서 고른 장소는 표시 범위 · 컬렉션 · 카테고리 · 줌과 관계없이 늘 보여 줌
  - 찜콩한(저장한) 장소 핀도 같은 격자 기준으로 묶음(#437). 저장 장소는 이미 모두 받아 오므로 프론트가 묶고(API 변경 없음), 화면 밖 핀은 그리지 않음. 17 이상은 낱개, 16 이하는 격자 묶음(SYSTEM 핀이 숨는 11 이하에서도 묶어서 보여 줌)
- [완료] **지도 표시 범위 (#300):** 내 지도에 그릴 핀의 종류를 회원이 고르고 계정에 저장. 예전 ‘저장한 곳만 보기’ 스위치를 대신함 (지도 공개 범위 #147 · #299는 폐기. 그 기능은 남이 내 핀을 보는 범위였고, 이 기능은 내가 내 지도에서 볼 범위)
  - `MINE_AND_FEED`(기본): 내 장소 + 게시물 장소 · `ALL`: 내 장소 + 게시물 장소 + `SYSTEM` 장소 · `MINE_ONLY`: 내 장소만 (검색도 저장한 장소 안에서만)
  - 내 장소 = 찜콩한 모든 장소(직접 만든 장소 · SYSTEM 장소 · 게시물 · 링크 가져오기에서 저장한 장소). 게시물 장소 = 내가 볼 수 있는 모든 게시물(내 글 전부, 남의 전체 공개, 팔로우한 사람의 팔로워 공개. 차단 · 삭제 · 숨김 제외)에 올라간 장소. 내 장소와 겹치면 내 장소 핀으로만 그림. 출처가 `SYSTEM`이 아니고 게시물에도 없는 장소(예전 카카오 · 남의 내 장소)는 그리지 않음
  - API: `GET /api/v1/me/map-settings` → `{ mapScope }`(저장한 적이 없으면 `MINE_AND_FEED`) · `PATCH /api/v1/me/map-settings` `{ mapScope }` → 저장한 값. 세 값 중 하나가 정확히 아니면(소문자 · 숫자 · 빠짐) 400 `INVALID_INPUT`
  - API: `GET /api/v1/feeds/places/in-bounds?bbox=서,남,동,북&category=` → `[{ place, postIds, postCount }]`(피드 지도 `/feeds/places`와 같은 모양, 장소별로 묶고 `postIds`는 최신순, 최대 500곳). 로그인 필수. `bbox`가 없거나 틀리면 400 `INVALID_INPUT`, 한 변이 16km를 넘으면 400 `BOUNDS_TOO_LARGE`
- [껍데기] 내 지도 검색: 기본은 일반 장소 검색(결과를 누르면 지도에서 보여 줌), 표시 범위가 ‘내 장소만’이면 검색은 저장 장소 안에서만 하고, 지도에도 게시물 · SYSTEM 장소 없이 저장한 곳만 표시 (`GET /feeds/places/in-bounds` · `GET /api/places`도 조회하지 않음)
  - 일반 장소 검색은 외부 지도 키워드 검색이 아니라 우리 DB를 검색합니다(5.20 지도 장소 검색, #366 · #262)
- [껍데기] 지역별 · 주제별 컬렉션 생성 (예: 성수동 숨겨진 카페, 제주도 노을 명소) (1차)
- [껍데기] 지도 · 컬렉션 공개 범위 설정 (1차)
- 카테고리 칩 편집: 보이기/숨기기 · 순서 바꾸기, 계정에 저장 (`GET/PUT /api/me/map-categories`, #294). 본문 · 응답은 `{ "categories": [보일 카테고리를 칩 순서대로] }`, 저장 전 GET은 기본값, 빈 목록은 모두 숨김. 잘못된 값은 400 `INVALID_MAP_CATEGORIES`. 카테고리는 장소의 종류라 이름 변경 · 새 카테고리 추가는 하지 않고, 나만의 분류는 컬렉션으로 거름
- 카테고리별 핀 색상 · 아이콘 구분
- [껍데기] 핀 색상 설정: 내 지도 오른쪽 위 설정 버튼 → 아래에서 올라오는 시트(커스텀 · 시스템 탭). 계정에 저장 (`GET/PUT /api/me/pin-colors`)
  - 커스텀: 내가 저장한 장소의 핀 색을 방문 상태(`WANT_TO_GO` · `VISITED`)별로 저장 핀 팔레트에서 고름 (`saved`)
    - 팔레트 키: `LIME` · `WHITE` · `GRAY` · `AMBER` · `FOREST` · `ROSE` · `VIOLET` · `NAVY` · `INK`. 기본값은 `WANT_TO_GO: LIME`, `VISITED: GRAY`(#490, 이전 기본값은 `WHITE`. 이미 저장한 회원 값은 그대로)
  - 시스템: 기본 제공 장소(`source_type = SYSTEM`)의 카테고리 핀 색을 카테고리별로 카테고리 핀 팔레트에서 고름 (`system`)
    - 팔레트 키: `ORANGE` · `BROWN` · `PINK` · `PURPLE` · `MAGENTA` · `TEAL` · `GREEN` · `INDIGO` · `SLATE` · `GRAY`. 기본값은 `place_category_mapping.md` 10.6
  - GET 응답: `{ "saved": { "WANT_TO_GO": "LIME", "VISITED": "GRAY" }, "system": { "RESTAURANT": "ORANGE", "CAFE": "BROWN", …(모든 카테고리) } }`. 저장 전에는 기본값을 돌려줌
  - PUT 요청: 바꿀 쪽만 보냄(`{ "saved": {…} }` 또는 `{ "system": {…} }`, 둘 다도 가능). 보낸 쪽은 키를 모두 채워야 함(`saved`는 두 상태, `system`은 모든 카테고리). 응답은 GET과 같은 전체 설정
    - 400: 둘 다 없음, 키가 빠지거나 모르는 키 · 색이 있음
  - 프론트는 모르는 색이나 빠진 값을 받으면 그 항목의 기본 색으로 보여 줌
- 장소별 개인 메모 · 사진
- 지도 화면 범위 기반 조회, 핀 클러스터링
- 컬렉션 링크 공유
- 다른 사람의 공개 컬렉션에서 장소를 내 지도로 개별 저장
- 방문 예정 / 방문 완료 상태 표시 (2차)
- 커스텀 장소 핀: 정식 업체가 아닌 거리·풍경 명소를 좌표로 직접 등록 (2차)

### A.4 AI 외부 링크 장소 가져오기 (1차 MVP)
- [껍데기] 외부 URL 입력 (블로그, 일반 웹페이지 우선)
- [껍데기] 접근 불가 시 텍스트 직접 붙여넣기 대체 입력
- [껍데기] 추출 진행 상태 표시
- [껍데기] 추출 결과 미리보기: 장소명 · 주소 · 지도 위치
- [껍데기] 장소별 일치도 표시, 불분명한 장소는 **"확인 필요"** 표시 (자동 저장하지 않음)
- [껍데기] 사용자가 선택 · 수정 후 컬렉션에 **일괄 저장**
- 링크 수집 · Gemini 추출 · 우리 DB 장소 매칭 · 진행 상태 API와 `/import` 화면 연결 (#333, 5.18)
- 동일 장소 중복 표시 (백엔드 `duplicateOf`)
- 장소별 원본 출처 링크 기록 (`saved_places.source_url`)
- 상가 정보 CSV를 SYSTEM 장소로 적재 (매칭 대상, #455 `backend/scripts/store-places`)
- 추출 정확도 · 중복 처리 개선 (2차)
- Instagram 등 추가 플랫폼은 공식 허용 범위 확인 후 확대

> 실제 추출(크롤링 · LLM · 장소 매칭)은 백엔드 담당(#333). 프론트는 "입력 → 진행 → 후보 검토/수정 → 일괄 저장" 화면 흐름에 집중합니다.

### A.5 사람 중심의 장소 추천
- [껍데기] 탐색 화면: 인기 컬렉션, 크리에이터 목록
- 지인이 저장 · 추천한 공개 장소 탐색
- 장소 상세에서 **지인의 후기** 우선 노출
- 크리에이터 컬렉션 구독
- 저장한 장소의 추천 출처 기록 ("○○님 게시물에서 찜함")

### A.6 방문 일정 및 동선 관리
- 날짜별 일정 생성 (1차, 기본 수동 생성)
- 내 지도에서 방문 희망 장소 선택
- 방문 순서 지정 (드래그로 순서 변경) · 시간이 정해진 곳만 고정 시간 (체류 시간 · 시간표는 두지 않음)
- 계획 완료 · 다시 수정, 일정 공유(문구) · 삭제
- 방문 기록: 전체 선택, 일정에 없었지만 들른 곳 추가. 다녀온 일정도 방문 기록을 다시 해서 고침(실제로 다닌 순서로 옮기기 · 안 간 곳 빼기 · 들른 곳 추가)
- 백엔드 구현 (#342, 5.19). 장소 검색(`GET /places/search`)은 #430에서 백엔드가 생겼고, `MEMBER_MAP_BACKEND=1`이 아니면 mock이라 검색으로 고른 장소는 mock id입니다
- 장소별 영업시간 · 휴무일 확인 (2차)
- 장소 간 이동 시간 · 거리 표시 (2차)
- 기본 동선 추천 및 최적화 (2차): 직선거리 어림값으로 동선 추천 (#395, 5.19). 외부 길찾기는 나중에 `route` 모듈에 붙임
- 일정 공유 (2차)
- 방문 완료 기록, 종료된 일정 보관 · 재사용(다녀온 일정의 장소만 가져와 새 일정 만들기, #375)

### A.7 일정 자동 점검 (보류)
> 일정 편집을 단순하게 바꾸면서 보류했습니다. 다시 넣는다면 막지 않고 안내만 하는 방식으로 검토합니다.

- 선택 날짜의 정기 휴무일 확인
- 영업시간과 방문 예정 시간 충돌 감지
- 일정 간 이동 시간 부족 감지
- 영업시간 정보가 없거나 불확실하면 확정하지 않고 **"확인 필요"** 표시
- 일정 변경 시 경로 재계산
- 날씨 정보 표시 (3차)
- AI 일정 추천 + 추천 이유 설명 (3차)

### A.8 확장 기능 (3차~4차)
- 위치 기반 스토리 · 체크인 (사진 1장 + 짧은 글, 시간 제한 노출, 위치 표시 지연)
- 크리에이터 신청·심사와 정산 계좌는 [5.17](#517-크리에이터-신청과-심사-현재-구현), 유료 판매와 관리자 등급 API는 [5.22](#522-유료-컬렉션-판매와-결제-및-구매)를 따릅니다. 회원·관리자 환불과 정산 마감도 5.22를 따릅니다. 수익 조회도 5.22를 따르며 실제 지급은 후속입니다.
- 유료 컬렉션 판매·결제·구매와 구매자 스냅샷은 [5.22](#522-유료-컬렉션-판매와-결제-및-구매)를 따릅니다.
  - 승인된 활동 크리에이터만 전체 공개 컬렉션에 가격을 정할 수 있음 (500~50,000원, 100원 단위)
  - 사지 않은 사람에게는 공개 적격 장소 최대 2곳만 미리보기하고, 나머지는 개수만 보여 줌. 구매 버튼과 checkout은 서버의 `canPurchase` 판정을 따름
  - Toss 테스트 카드 결제창을 준비·승인 API로 연결. 레거시 `POST /collections/{id}/purchase`는 차단
  - 컬렉션 응답에 `price` · `saleStatus` · `isPurchased` · `isLocked` · `ratingAverage` · `ratingCount` · `salesCount`, 상세에 `canPurchase` · `lockedPlaceCount` · `myRating`
- Plus 구독 화면
- 알림: 앱 안 알림(팔로우 · 좋아요 · 댓글) 백엔드 · 화면 연동 (#319, 5.16), 푸시(팔로우 · 좋아요 · 댓글 · 메시지, FCM, #383, 5.21). 일정 · 구매 알림은 남음
- 모바일 네이티브 앱, 다국어, 해외 지도
- 회원 문의 접수와 관리자 처리, VOC 분석은 [5.30](#530-회원-문의-556)을 따릅니다.

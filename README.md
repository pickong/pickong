<div align="center">

<img src="frontend/public/icons/icon-192.png" alt="찜콩 로고" width="96" />

# 찜콩 (Pickong)

**당신의 마침표. 누군가의 "따옴표"가 됩니다**<br/>
취향과 경험이 쌓이는 소셜 지도

[![Next.js](https://img.shields.io/badge/Next.js-16-000000?logo=nextdotjs&logoColor=white)](frontend/)
[![React](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)](frontend/)
[![TypeScript](https://img.shields.io/badge/TypeScript-strict-3178C6?logo=typescript&logoColor=white)](frontend/)
[![Tailwind CSS](https://img.shields.io/badge/Tailwind_CSS-4-06B6D4?logo=tailwindcss&logoColor=white)](frontend/)
<br/>
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1-6DB33F?logo=springboot&logoColor=white)](backend/)
[![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](backend/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-PostGIS-4169E1?logo=postgresql&logoColor=white)](backend/)
[![Redis](https://img.shields.io/badge/Redis-7-DC382D?logo=redis&logoColor=white)](backend/)

[**🌐 서비스 바로가기**](https://pickong.newlecture.com) · [공통 설계](common_blueprint.md) · [프론트 설계](frontend_blueprint.md) · [백엔드 설계](backend_blueprint.md) · [개발 규칙](AGENT.md)

</div>

---

## 목차

- [소개](#-소개)
- [주요 기능](#-주요-기능)
- [기술 스택](#-기술-스택)
- [빠른 시작](#-빠른-시작)
- [문서](#-문서)
- [폴더 구조](#-폴더-구조)
- [운영 배포](#-운영-배포)

## 📍 소개

찜콩은 가 본 곳과 가고 싶은 곳을 지도에 모으고, 다른 사람의 취향을 따라 다음 장소를 찾는 소셜 지도 서비스입니다.

```
  발견  →  저장  →  계획  →  방문  →  공유
```

| 단계 | 하는 일 |
| --- | --- |
| 🔍 **발견** | 피드, 탐색, 공개 컬렉션, 외부 링크 가져오기 |
| 💾 **저장** | 게시물 · 장소 · 컬렉션의 "찜" 버튼, 링크 추출 결과 일괄 저장 |
| 🗓️ **계획** | 일정 편집 (순서 정하기 · 예약 있는 곳만 고정 시간) |
| 🚶 **방문** | 방문 예정 / 완료 표시 |
| 📣 **공유** | 게시물 작성, 컬렉션 · 일정 공개 |

## ✨ 주요 기능

| 기능 | 설명 |
| --- | --- |
| 🗺️ **나만의 지도** | 찜한 장소와 다녀온 장소를 지도 한 장에 모아 보기 |
| 📰 **위치 기반 소셜 피드** | 장소가 붙은 게시물 · 좋아요 · 댓글 · 팔로우 |
| 📚 **장소 컬렉션** | 테마별 장소 묶음을 공개하거나 유료로 판매 |
| 🤖 **AI 링크 가져오기** | 블로그 · 웹페이지 링크나 붙여넣은 글에서 장소를 뽑아 한 번에 저장 (Gemini) |
| 🧭 **일정과 동선** | 방문 순서, 도보 경로, 하루 전 · 당일 리마인드 알림 |
| 💬 **DM · 그룹 채팅** | WebSocket(STOMP) 실시간 채팅, 사진 · 장소 · 게시물 공유 |
| 🔔 **알림 · 푸시** | 앱 안 알림과 FCM 웹 푸시, 항목별 알림 설정 |
| 🛡️ **관리자** | 장소 · 회원 · 컬렉션 관리, 역할별 권한, 매출 · 운영 지표 |

전체 기능 정리는 [common_blueprint.md 부록 A](common_blueprint.md#부록-a-기능-정리)에 있습니다.

## 🛠 기술 스택

| 영역 | 사용 기술 |
| --- | --- |
| **프론트엔드** | Next.js 16 (App Router) · React 19 · TypeScript strict · Tailwind CSS 4 · TanStack Query · Vitest |
| **백엔드** | Spring Boot 4.1 · Java 21 · Gradle 9.8 · 모듈러 모놀리스 + 헥사고날 구조 |
| **데이터** | PostgreSQL 16 + PostGIS · Flyway · Redis 7 (채팅 Pub/Sub) |
| **실시간** | WebSocket + STOMP |
| **외부 연동** | 카카오 · Google 소셜 로그인 · 네이버 지도 · Supabase Storage (S3 호환) · Gemini API · Firebase Cloud Messaging · Toss Payments (테스트) |
| **인프라** | Docker Compose · nginx · GitHub Actions · GHCR |

## 🚀 빠른 시작

**필요한 도구**

- Node.js 24 이상 (mock 서버가 TypeScript를 바로 실행합니다)
- JDK 21

**실행**

| 대상 | 명령 | 주소 |
| --- | --- | --- |
| 프론트 + mock API | `cd frontend && npm ci && npm run dev` | http://localhost:3000 (mock: 4000) |
| 백엔드 | `cd backend && ./gradlew bootRun` | http://localhost:8080 |

> [!NOTE]
> 기본 프론트 모드는 **Mock**입니다. 관리자 지도는 Mock 또는 구현된 백엔드 경로만 연결하는 모드로 실행할 수 있습니다. 회원 지도 · 상세와 기존 저장 API의 실제 연동은 격리 검증 옵션으로 켭니다. 기본 Mock은 관리자도 로그인한 뒤 사용합니다.
>
> 자세한 내용: [프론트 실행](frontend/README.md#mock-api--실제-백엔드) · [백엔드 검증과 배포](backend/README.md#관리자-지도-검증과-배포-점검) · [관리자 지도 API 계약](common_blueprint.md#511-관리자-지도-장소와-사진)

## 📖 문서

| 문서 | 내용 |
| --- | --- |
| [AGENT.md](AGENT.md) | 공통 개발 규칙 (브랜치 · 커밋 · PR · 빌드 · 릴리스) |
| [common_blueprint.md](common_blueprint.md) | 프론트 · 백엔드 공통 설계 (API 계약 · 용어 · 기능 정리) |
| [frontend_blueprint.md](frontend_blueprint.md) | 프론트엔드 설계 (폴더 구조 · 계층 규칙 · 라우트 맵 · 엔티티 모델) |
| [backend_blueprint.md](backend_blueprint.md) | 백엔드 설계 (헥사고날 구조 · 모듈 · 영속성 · 보안) |
| [docs/place-matching.md](docs/place-matching.md) | 링크 가져오기 장소 매칭 개선 기록 (합성 데이터 정확도 · 로컬 검색 성능) |
| [frontend/README.md](frontend/README.md) | 프론트 실행 · mock 전환 · 폴더 설명 |
| [backend/README.md](backend/README.md) | 백엔드 실행 · 프론트와 맞출 API 계약 |

## 📂 폴더 구조

<details>
<summary>펼쳐 보기</summary>

```
pickong/
├── README.md                    저장소 안내 (이 문서)
├── AGENT.md                     공통 개발 규칙 (브랜치 · 커밋 · PR · 빌드)
├── common_blueprint.md          프론트·백엔드 공통 설계 (API 계약 · 용어 · 기능 정리)
├── frontend_blueprint.md        프론트엔드 설계 문서
├── backend_blueprint.md         백엔드 설계 문서 (헥사고날 구조)
├── .gitignore                   공통 무시 규칙 (OS · IDE · 로그 · 환경변수)
├── .editorconfig                공통 에디터 설정 (인코딩 · 줄바꿈 · 들여쓰기)
│
├── frontend/                    Next.js (App Router) · TypeScript · Tailwind
│   ├── src/
│   │   ├── app/                 라우트와 페이지 전용 코드
│   │   │   ├── (main)/(tabs)/   하단 내비게이션 화면: 홈 · 내 지도 · 컬렉션 · DM · 프로필(일정 탭 포함)
│   │   │   ├── (main)/(sub)/    세부 작업 화면: 게시물 작성 · 장소 · 링크 가져오기 · 검색 · DM 대화방 · 설정 등
│   │   │   └── globals.css      디자인 토큰 (@theme)
│   │   ├── widgets/             여러 기능을 조합한 화면 블록 (post-card)
│   │   ├── features/            사용자 동작 단위 (save-place · like-post · bookmark-post ...)
│   │   ├── entities/            도메인 모델 · API · 표시 UI (user · place · post · collection · plan)
│   │   └── shared/              도메인을 모르는 공통 코드 (ui · map · api · lib · config)
│   ├── mocks/                   개발용 mock API 서버 (handlers: 응답 규칙, fixtures: 샘플 데이터)
│   ├── public/                  정적 파일 (예시 사진)
│   └── README.md                프론트 실행 · mock 전환 · 폴더 설명
│
└── backend/                     Spring Boot 4.1 · Java 21 · Gradle
    ├── src/main/java/com/pickong/
    ├── src/main/resources/      application.yml
    ├── src/test/java/com/pickong/
    ├── build.gradle             의존성 · 빌드 설정
    ├── settings.gradle          프로젝트 이름
    ├── gradlew                  Gradle Wrapper (Gradle 설치 없이 실행, Windows는 gradlew.bat)
    ├── gradle/wrapper/          Wrapper가 내려받을 Gradle 버전 (9.8.2)
    └── README.md                백엔드 실행 · 프론트와 맞출 API 계약
```

</details>

공통 API 계약은 [common_blueprint.md](common_blueprint.md), 계층 규칙과 코드 배치 기준은 [frontend_blueprint.md](frontend_blueprint.md)와 [backend_blueprint.md](backend_blueprint.md)에 있습니다.

## 🚢 운영 배포

운영 주소는 **https://pickong.newlecture.com** 입니다. 여러 팀이 같이 쓰는 서버라 우리는 `127.0.0.1:3015` 하나만 엽니다. 서버의 호스트 프록시가 HTTPS를 끝내고 이 포트로 넘겨 줍니다.

```
호스트 프록시(443) → proxy(nginx, 3015) ─┬─ /api/v1/ws (채팅 WebSocket) → backend:8080
                                          └─ 나머지 (화면 · /api/*)      → frontend:3000 → (rewrites) backend:8080
backend → db(PostGIS) · redis      ※ 바깥에 포트를 여는 건 proxy뿐
```

### 자동 배포

`dev → main` PR을 병합하면 GitHub Actions([`.github/workflows/deploy.yml`](.github/workflows/deploy.yml))가 배포합니다. 서버에서는 빌드하지 않습니다.

1. 백엔드 테스트
2. 이미지 빌드 → GHCR (`ghcr.io/pickong/pickong-{frontend,backend}:<커밋 SHA>`)
3. 서버에 SSH 접속
4. `deploy/deploy.sh` 실행 (pull → up → healthy 확인 → nginx 다시 읽기)

- **수동 배포:** Actions의 Deploy → Run workflow(main)
- **되돌리기:** Actions에서 예전 Deploy 실행을 **Re-run** 합니다. 저장소를 옮기기 전(2026-12-21 이전) 실행은 이미지 주소가 달라 Re-run으로 되돌릴 수 없습니다.

> [!WARNING]
> Flyway 마이그레이션은 되돌아가지 않습니다. 스키마가 바뀐 릴리스는 이미지만 되돌리면 옛 코드와 DB가 맞지 않을 수 있으니, 이때는 되돌리는 대신 고친 커밋으로 다시 배포합니다.

### 설정값 위치

| 위치 | 값 |
| --- | --- |
| GitHub `production` Environment (main에서만 사용) · Secrets | `DEPLOY_SSH_KEY`(배포 전용 SSH 개인키), `DEPLOY_KNOWN_HOSTS`(서버 호스트 키), `DEPLOY_SSH_PORT`(서버 SSH 포트, 저장소에 적지 않음) |
| GitHub `production` Environment · Variables | 프론트 빌드 값: `NEXT_PUBLIC_NAVER_MAP_CLIENT_ID` · `NEXT_PUBLIC_ADMIN_MEDIA_UPLOAD_ENDPOINT` · `MEDIA_PUBLIC_HOST` · `NEXT_PUBLIC_TOSS_CLIENT_KEY`(필수), `NEXT_PUBLIC_NAVER_MAP_STYLE_ID` · `NEXT_PUBLIC_NAVER_MAP_GL` · `NEXT_PUBLIC_FIREBASE_*`(선택) |
| 서버 `~/app/pickong/.env` | `DB_PASSWORD` (`.env.prod.example`), `IMAGE_TAG`(배포가 적음) |
| 서버 `~/app/pickong/backend/.env` | JWT_SECRET · 소셜 로그인 · 저장소 · 외부 API 키 (`backend/.env.example`) |

- `NEXT_PUBLIC_TOSS_CLIENT_KEY`는 `test_ck_`로 시작하는 테스트용 Toss 공개 클라이언트 키이며, GitHub 저장소의 Settings → Environments → production → Environment variables에 등록합니다.
- 프론트 빌드 값은 `next build`에서 고정되며, 변경은 새 이미지가 배포될 때 반영됩니다.
- `FRONTEND_BASE_URL` · `COOKIE_SECURE` · DB · Redis 주소는 `compose.prod.yml`이 넣으므로 `backend/.env`의 값은 쓰이지 않습니다.

### 확인 · 로그 (서버)

```bash
cd ~/app/pickong
docker compose -f compose.prod.yml ps                 # 전부 running, backend healthy
docker compose -f compose.prod.yml logs -f backend
curl -fsS http://127.0.0.1:3015/api/v1/actuator/health
```

> [!IMPORTANT]
> `compose.prod.yml`은 이것 하나만 씁니다. `compose.yml`과 합치거나 `-f` 없이 `docker compose`를 부르면 로컬 개발 구성(mock · bootRun)이 뜹니다.

### 처음 한 번 하는 작업

<details>
<summary><b>서버 준비</b></summary>

<br/>

저장소를 `~/app/pickong`에 clone하고 `.env` · `backend/.env`를 만든 뒤(`chmod 600`), 배포 전용 SSH 공개키를 `~/.ssh/authorized_keys`에 넣습니다. 서버 저장소는 배포가 `git checkout`으로 맞추므로 손으로 고치거나 `git pull` 하지 않습니다.

</details>

<details>
<summary><b>장소 데이터 적재 (DB마다)</b></summary>

<br/>

마이그레이션에는 장소가 없어서, 그대로 두면 장소 검색과 지도의 기본 장소(SYSTEM) 층이 비어 있습니다. 저장소 루트의 상가(상권)정보 CSV를 SYSTEM 장소로 넣습니다(#455, 약 5.6만 곳). 배포가 끝나 `place_external_refs` 마이그레이션이 적용된 뒤 실행합니다. 다시 실행해도 이미 넣은 상가는 건너뜁니다.

```bash
cd ~/app/pickong
bash backend/scripts/store-places/load.sh             # 저장소 루트의 *.csv 전부 → pickong-db-1
docker exec pickong-db-1 psql -U pickong -d pickong -c "select source_type, count(*) from places group by 1"
```

로컬 DB도 같은 명령입니다(백엔드를 한 번 띄워 마이그레이션을 적용한 뒤). 컨테이너 이름이 다르면 `DB_CONTAINER=...`로 넘깁니다. 규칙은 backend_blueprint의 place '상가 정보 적재'에 있습니다.

</details>

<details>
<summary><b>외부 콘솔에 운영 도메인 등록</b></summary>

<br/>

- 카카오 · Google 로그인 Redirect URI: `https://pickong.newlecture.com/api/v1/auth/oauth2/callback/kakao`, `.../google`
- 네이버 지도 Web 서비스 URL
- 웹 푸시는 Firebase Cloud Messaging만 쓰고 Firebase 로그인은 쓰지 않아 승인 도메인 등록이 필요 없습니다.

</details>

<details>
<summary><b>로컬에서 운영 구성 시험</b></summary>

<br/>

운영 DB 볼륨과 섞이지 않게 프로젝트 이름을 따로 줍니다.

```bash
docker build --target runner -t ghcr.io/pickong/pickong-backend:local backend
docker build --target runner --build-arg NEXT_PUBLIC_NAVER_MAP_CLIENT_ID=... -t ghcr.io/pickong/pickong-frontend:local frontend
IMAGE_TAG=local DB_PASSWORD=test docker compose -p pickong-prodtest -f compose.prod.yml up -d --wait
docker compose -p pickong-prodtest -f compose.prod.yml down -v
```

</details>

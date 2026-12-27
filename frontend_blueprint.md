# 찜콩 (Pickong) — Frontend Blueprint

`찜콩_기획서.pdf`를 바탕으로 정리한 **프론트엔드 설계 문서**입니다.
백엔드(Spring Boot) 없이 프론트엔드 기본 틀을 먼저 만들고, 이후 실제 API로 전환하는 것을 전제로 합니다.

> 프론트·백엔드 공통 내용(설계 기준, 핵심 사용자 흐름, API 계약, 기능 정리)은 [common_blueprint.md](common_blueprint.md),
> 백엔드 구조는 [backend_blueprint.md](backend_blueprint.md)에 있습니다.

---

## 0. 기술 스택 · 디자인 방향

| 구분 | 선택 | 비고 |
| --- | --- | --- |
| 프레임워크 | Next.js (App Router) | Next.js 16 기준 (`proxy.ts`). 15 이하라면 `middleware.ts` |
| UI | React | Server Component 기본, 필요한 곳만 Client Component |
| 언어 | TypeScript (strict) | |
| 스타일 | Tailwind CSS | 디자인 토큰은 `app/globals.css`의 `@theme` 한 곳에서 정의 |
| 서버 상태 | TanStack Query | **클라이언트에서 다시 조회·변경되는 데이터에만** 사용 (8장) |
| 클라이언트 전역 상태 | Zustand | **초기에는 사용하지 않음.** 도입 조건은 8장 |
| 지도 | Naver Maps JS SDK | `shared/map` 안에서만 SDK를 직접 사용 (`shared/map/naver/`) |
| 폼 | React Hook Form + Zod | 스키마는 폼 옆에 둠 |
| 실시간 | `@stomp/stompjs` | DM · 그룹 채팅. 연결은 `shared/realtime`에서만 (8.8) |
| Mock | MSW 기반 독립 mock 서버 (제안) | API 주소만 바꿔서 실제 백엔드로 전환 |
| 테스트 | Vitest + Testing Library, Playwright (제안) | 순수 로직 단위 테스트 우선 |
| 구조 검사 | ESLint + `eslint-plugin-boundaries` (제안) | 계층 의존 규칙을 리뷰가 아닌 lint로 강제 |
| 백엔드 | Spring Boot + PostgreSQL/PostGIS | [backend_blueprint.md](backend_blueprint.md) |

**디자인 방향 (확정):** 흰색 바탕의 평면적인 모바일 웹 UI. 사진이 주요 콘텐츠이고, 주요 액션과 선택 상태에만 라임 계열을 씁니다. 폰트는 Noto Sans KR, 기준 화면 390 × 844 (360~480px 유동, 데스크톱은 가운데 열).
색상 값은 `app/globals.css`의 `@theme` 한 곳에서만 정의하고, 컴포넌트에는 토큰 이름만 씁니다 (hex 직접 사용 금지).

| 토큰 | 값 | 역할 |
| --- | --- | --- |
| `bg` | `#FFFFFF` | 메인 배경 · 바텀시트 · 헤더 · 하단 내비게이션 |
| `soft` | `#F7FCEB` | 라임 화이트: 설명 영역 · 안내 카드 · 위치 확인 배경 · 입력창 |
| `selected` | `#F1FAD9` | 라임 크림: 체크박스 선택 배경 · 선택된 칩 · 작은 선택 요소 |
| `primary` | `#84CC16` | 메인 라임그린: 주요 CTA · 브랜드 포인트 · 핀 |
| `primary-deep` | `#4D7C0F` | 딥 그린: 체크 표시 · 연한 라임 위 강조 텍스트 · 선택 아이콘 |
| `on-primary` | `#1A2E05` | 라임그린 위 텍스트 (흰색은 대비 부족) |
| `ink` / `ink-sub` / `ink-faint` / `line` | 중립색 | 본문 / 부가 설명 / 메타 / 구분선 |
| `warning` · `danger` (+ `-soft`) | 앰버 · 레드 | 경고 · 오류. 일반 선택 상태(라임)와 섞지 않음 |

핵심 사용자 흐름(발견 → 저장 → 계획 → 방문 → 공유)은 [common_blueprint.md](common_blueprint.md) 4장에 있습니다.

---

## 1. 기존 구조의 장점과 문제점

### 장점
- `app/`은 라우팅만 담당한다는 방향이 있었다.
- 도메인 단위로 코드를 묶으려 했다.
- API 호출 레이어를 컴포넌트와 분리하려 했다.
- 지도 SDK를 adapter로 감싸서 교체 가능성을 고려했다.
- 기능을 기획서 출시 단계별로 정리해서 범위가 명확했다.

### 문제점

| # | 문제 | 유지보수에서 생기는 일 |
| --- | --- | --- |
| 1 | **모든 UI가 `features/`에 들어감.** `PlanEditor`, `CommentList`, 링크 가져오기 화면 전체처럼 한 페이지에서만 쓰는 코드도 feature로 분리 | 페이지 하나를 고칠 때 `app/`과 `features/`를 오가야 함. `features/`가 사실상 페이지 폴더의 복제본이 됨 |
| 2 | **feature 간 조합 규칙이 없음.** `FeedCard`(feed) 안에 `SavePlaceButton`(place)을 넣으면서 "index.ts면 import 허용"이라는 예외를 둠 | feature끼리 서로 import하게 되고 순환 의존이 생김. 한 feature를 고치면 어디가 깨질지 예측할 수 없음 |
| 3 | **전역 `types/` 폴더.** 도메인 타입의 소유자가 없고, API 응답(DTO)과 화면용 모델 구분이 없음 | 백엔드 필드명 하나가 바뀌면 그 타입을 쓰는 모든 컴포넌트를 수정해야 함 |
| 4 | **API 함수마다 `if (USE_MOCK)` 분기** | 코드 경로가 둘이라 실제 경로가 테스트되지 않음. 백엔드 연결 시 모든 API 파일을 다시 손대야 함 |
| 5 | **Server/Client 구분 없음.** 모든 데이터를 훅으로 가져오는 구조, `loading`/`error` 처리 없음, 공유 링크용 공개 페이지·SEO 미고려 | 결국 모든 페이지가 Client Component가 되기 쉬움. 첫 화면이 느리고 공유 링크 미리보기가 안 됨 |
| 6 | **Zustand `authStore`, `uiStore`** | 세션의 원본은 서버 쿠키인데 클라이언트 store에 복제하면 둘이 어긋남. 바텀시트 열림 같은 상태는 지역 상태로 충분함 |
| 7 | **일정 계산 로직의 경계가 불명확.** `validatePlan.ts`가 훅들과 같은 feature 안에 섞여 있음 | 계산 로직이 컴포넌트·훅에 엉키기 쉽고, 단위 테스트를 하기 어려움 |
| 8 | **지도 adapter가 `features/map` 안에 있음** | 컬렉션·일정·링크 가져오기 화면도 지도가 필요한데, 그러려면 다른 feature의 내부에 의존해야 함. 지도는 도메인과 무관한 인프라임 |
| 9 | **`components/layout`이 전역에 있음** | 헤더·하단 탭은 `(main)` 레이아웃에서만 쓰는데 전역에 있어서 사용 범위가 드러나지 않음 |

---

## 2. 유지할 부분과 변경할 부분

### 유지

| 항목 | 이유 |
| --- | --- |
| 기술 스택, 디자인 방향 | 이미 결정된 사항 |
| 기능 요구사항, 출시 단계, 라우트 | 기획서 기준. 기능은 [common_blueprint.md](common_blueprint.md) 부록 A, 라우트는 이 문서 부록 B에 보존 |
| 도메인 단위로 묶는 방식 | 담당자별로 병렬 개발하기 좋음 |
| API 레이어 분리 | 백엔드 계약이 바뀔 때 영향을 한곳에 가둠 |
| 지도 SDK 경계 | 위치만 `shared/map`으로 옮기고 유지 |

### 변경

| 변경 | 이유 |
| --- | --- |
| **사용 범위에 따라 배치** (페이지 → 상위 라우트 → features/widgets → shared) | 페이지 전용 코드는 페이지 옆에 두어 찾기 쉽게 하고, 진짜 재사용되는 코드만 위로 올림 |
| **FSD 계층 일부 도입:** `app` · `widgets` · `features` · `entities` · `shared`. 단, **필요한 슬라이스만 생성** | 의존 방향을 한 방향으로 고정. feature끼리의 의존을 금지하고 조합은 위 계층에서 함 |
| **`widgets/`는 1개(`feed-card`)로 시작** | 여러 페이지에서 똑같이 조합되는 블록이 현재 이것뿐이기 때문 |
| **전역 `types/` 삭제** → 엔티티별 `model.ts` + `api/dto.ts` + `api/mapper.ts` | 타입마다 소유자가 생기고, DTO 변경이 mapper에서 멈춤 |
| **mock은 HTTP 계층에서** (독립 mock 서버) | API 코드가 한 경로가 됨. 전환은 환경변수 하나 |
| **`page.tsx`는 항상 Server Component** | 첫 화면 렌더링, SEO, 서버 전용 코드 보호 |
| **라우트별 `loading.tsx` / `error.tsx` / `not-found.tsx`** | 데이터를 가져오는 페이지의 대기·오류 처리를 표준화 |
| **Zustand 초기 미사용** | 세션은 서버 → Context로 읽기 전용 전달. 나머지는 지역 상태와 URL 상태로 해결 |
| **일정 계산 로직을 순수 함수로 분리** (`entities/plan/model`) | React 없이 단위 테스트 가능. 화면(드래그 라이브러리 등)을 바꿔도 규칙은 그대로 |
| **지도는 `shared/map`**, 네이버 SDK는 `shared/map/naver/` 안에서만 | 모든 페이지가 같은 지도 컴포넌트를 쓰고, SDK 교체 영향은 폴더 하나로 끝남 |

---

## 3. 개선한 전체 폴더 구조

> `(2차)`, `(3차)`는 해당 출시 단계에 생기는 파일입니다. **지금 만들지 않습니다.**
> 폴더 안의 파일 목록은 예시이며, 실제로 필요할 때 만듭니다. 비어 있는 계층 폴더를 미리 만들지 않습니다.

```
pickong/
├── README.md                               # 저장소 안내 · 실행 방법
├── common_blueprint.md                     # 프론트·백엔드 공통 설계
├── frontend_blueprint.md                   # 이 문서
├── backend_blueprint.md                    # 백엔드 설계
├── .gitignore · .editorconfig              # 프론트·백엔드 공통 설정
├── backend/                                # Spring Boot (backend_blueprint.md)
└── frontend/
    ├── public/
    │   ├── images/                         # logo.svg, mascot.png
    │   └── icons/pins/                     # 카테고리별 핀 아이콘
    │
    ├── mocks/                              # 개발용 mock 서버 (앱 번들에 포함되지 않음)
    │   ├── fixtures/                       # DTO 형태 샘플 데이터 (users, places, posts, collections, plans, imports)
    │   │   └── placeSubmissions.ts         # 회원 접수와 관리자 심사가 공유하는 Mock 제보 시드
    │   ├── handlers/                       # 리소스별 요청 핸들러 (API 계약 기준)
    │   │   └── placeSubmissions.ts         # 제보 목록·상세·승인·반려·접수. 실제 API와 같은 경로
    │   └── server.ts                       # localhost:4000. placeSubmissionRoutes 등록
    │
    ├── e2e/                                # Playwright 핵심 흐름 테스트 (1차 후반)
    │
    ├── src/
    │   ├── proxy.ts                        # 로그인 필요 경로 접근 제어 (Next 15 이하: middleware.ts)
    │   │
    │   ├── app/                            # ── 라우팅 + 페이지 전용 코드
    │   │   ├── layout.tsx                  # Server: html, 폰트, 세션 조회 → Providers
    │   │   ├── providers.tsx               # Client: QueryClientProvider, SessionProvider
    │   │   ├── globals.css                 # Tailwind + 디자인 토큰(@theme)
    │   │   ├── _components/splash/         # 첫 진입 스플래시: SplashScreen(body 맨 앞) · 부위별 SVG 레이어 · splash.css · 타이밍 splashTimeline.ts
    │   │   ├── dev/splash/                 # 개발 전용 스플래시 미리보기 (운영 빌드에서는 404)
    │   │   ├── global-error.tsx
    │   │   ├── not-found.tsx
    │   │   ├── (auth)/
    │   │   │   ├── page.tsx                # / 시작 화면 (공개). 시작하기 → /login. 로그인 상태면 /feed로
    │   │   │   ├── _components/AuthUi.tsx  # 시작·로그인·온보딩 공통 입력창·체크박스·알약 버튼
    │   │   │   ├── login/                  # 로그인 · 회원가입 통합 (카카오 · Google)
    │   │   │   │   ├── page.tsx                # Server: 내 지도 그림 + 소셜 로그인 버튼(<a>)
    │   │   │   │   ├── _lib/loginError.ts      # ?error= 사유 코드 → 안내 문구
    │   │   │   │   └── _components/            # LoginHero, SocialLoginButton, LoginErrorNotice(Client)
    │   │   │   └── signup/                 # 최초 가입 온보딩 (소셜 인증을 마친 신규 회원만)
    │   │   │       ├── page.tsx
    │   │   │       ├── _api/signupApi.ts       # 가입 세션 조회 · 완료 · 그만두기
    │   │   │       ├── _lib/signup.ts          # 단계 순서, 아이디 기본값, 약관 동의
    │   │   │       └── _components/
    │   │   │           ├── SignupFlow.tsx      # 아이디 → 프로필 사진 · 이름(건너뛰기) → 약관 동의 시트
    │   │   │           ├── NicknameStep.tsx · ProfileStep.tsx · TermsSheet.tsx
    │   │   │           └── SignupUi.tsx        # 단계 화면 틀, o──o──o 진행 표시
    │   │   │
    │   │   ├── (admin)/                    # 관리자
    │   │   │   └── admin/
    │   │   │       ├── page.tsx            # /admin
    │   │   │       ├── AdminDashboard.tsx  # 통계와 처리할 일. 왼쪽 메뉴는 _components/AdminShell.tsx
    │   │   │       ├── places/             # 지도 관리. 제보 심사와 별도. 파일은 9.4
    │   │   │       └── place-submissions/  # 기존 관리자 제보 목록·상세
    │   │   │           ├── page.tsx        # /admin/place-submissions
    │   │   │           ├── PlaceSubmissionsScreen.tsx  # 상태 집계·탭, 장소명·제보자 검색, 카테고리·정렬
    │   │   │           ├── _components/
    │   │   │           │   └── SubmissionStatusBadge.tsx
    │   │   │           ├── _lib/
    │   │   │           │   ├── filterSubmissions.ts
    │   │   │           │   └── filterSubmissions.test.ts
    │   │   │           └── [id]/
    │   │   │               ├── page.tsx    # /admin/place-submissions/[id]
    │   │   │               └── PlaceSubmissionDetailScreen.tsx  # 승인·반려
    │   │   │
    │   │   └── (main)/                     # 앱 셸 레이아웃 (헤더 + 하단 탭)
    │   │       ├── layout.tsx
    │   │       ├── error.tsx               # (main) 공통 오류 화면
    │   │       ├── _components/            # (main) 전체에서만 쓰는 것
    │   │       │   ├── AppHeader.tsx
    │   │       │   ├── BottomTabBar.tsx
    │   │       │   ├── SideNav.tsx         # 데스크톱
    │   │       │   ├── ComposeMenu.tsx     # ➕ 게시물 작성 / 링크 가져오기
    │   │       │   └── LogoutButton.tsx    # 헤더 메뉴 + settings에서 사용
    │   │       ├── _lib/
    │   │       │   ├── mapSession.ts       # 지도 탭의 마지막 카메라 · 내 위치 (map, places/new에서 사용)
    │   │       │   └── mapSession.test.ts
    │   │       │
    │   │       ├── feed/
    │   │       │   ├── page.tsx
    │   │       │   ├── loading.tsx
    │   │       │   └── _components/
    │   │       │       ├── FeedList.tsx
    │   │       │       └── FeedEmpty.tsx
    │   │       │
    │   │       ├── explore/
    │   │       │   ├── page.tsx
    │   │       │   ├── loading.tsx
    │   │       │   └── _components/
    │   │       │       ├── PopularCollections.tsx
    │   │       │       ├── CreatorList.tsx
    │   │       │       └── FriendsPicks.tsx
    │   │       │
    │   │       ├── map/
    │   │       │   ├── page.tsx
    │   │       │   ├── loading.tsx
    │   │       │   ├── _components/
    │   │       │   │   ├── MyMap.tsx
    │   │       │   │   ├── MapFilterBar.tsx
    │   │       │   │   ├── MapSearch.tsx
    │   │       │   │   └── PlaceSummarySheet.tsx
    │   │       │   └── _lib/
    │   │       │       ├── filterSavedPlaces.ts
    │   │       │       └── filterSavedPlaces.test.ts
    │   │       │
    │   │       ├── posts/
    │   │       │   ├── new/
    │   │       │   │   ├── page.tsx
    │   │       │   │   └── _components/
    │   │       │   │       ├── PostEditor.tsx
    │   │       │   │       ├── PhotoUploader.tsx
    │   │       │   │       └── postSchema.ts
    │   │       │   └── [postId]/
    │   │       │       ├── page.tsx
    │   │       │       ├── loading.tsx
    │   │       │       ├── not-found.tsx
    │   │       │       ├── _components/
    │   │       │       │   ├── CommentSection.tsx
    │   │       │       │   └── CommentInput.tsx
    │   │       │       └── _api/
    │   │       │           └── comments.ts     # 댓글 API + DTO + mapper (이 페이지에서만 사용)
    │   │       │
    │   │       ├── places/
    │   │       │   ├── new/                    # 실제 파일은 (main)/(sub)/places/new
    │   │       │   │   ├── page.tsx            # /places/new
    │   │       │   │   └── NewPlaceScreen.tsx  # 좌표를 고른 뒤 내 장소 만들기와 사진 단계
    │   │       │   ├── [placeId]/
    │   │       │   │   ├── submit/            # 회원 장소 제보
    │   │       │   │   ├── page.tsx
    │   │       │   │   ├── loading.tsx
    │   │       │   │   ├── not-found.tsx
    │   │       │   │   └── _components/
    │   │       │   │       ├── PlaceHeader.tsx
    │   │       │   │       ├── BusinessHoursTable.tsx
    │   │       │   │       ├── FriendReviews.tsx
    │   │       │   │       └── PlacePosts.tsx
    │   │       │   └── custom/new/                 # (2차)
    │   │       │       ├── page.tsx
    │   │       │       └── _components/
    │   │       │           ├── CustomPlaceForm.tsx
    │   │       │           └── CoordinatePicker.tsx
    │   │       │
    │   │       ├── collections/
    │   │       │   ├── page.tsx                    # 내 컬렉션 목록
    │   │       │   ├── loading.tsx
    │   │       │   ├── new/
    │   │       │   │   ├── page.tsx
    │   │       │   │   └── _components/
    │   │       │   │       ├── CollectionForm.tsx  # 편집 화면이 생기면 collections/_components로 승격
    │   │       │   │       └── PinStylePicker.tsx
    │   │       │   └── [collectionId]/             # 공개 컬렉션 공유 링크 (공개, SEO)
    │   │       │       ├── page.tsx
    │   │       │       ├── loading.tsx
    │   │       │       ├── not-found.tsx
    │   │       │       └── _components/
    │   │       │           ├── CollectionMap.tsx
    │   │       │           ├── CollectionPlaceList.tsx
    │   │       │           └── ShareLinkButton.tsx
    │   │       │
    │   │       ├── import/                         # AI 외부 링크 장소 가져오기 (이 페이지에서만 사용)
    │   │       │   ├── page.tsx
    │   │       │   ├── _components/
    │   │       │   │   ├── ImportFlow.tsx          # 단계 전환: 입력 → 진행 → 검토 → 저장
    │   │       │   │   ├── UrlInputForm.tsx
    │   │       │   │   ├── ManualTextInput.tsx
    │   │       │   │   ├── ExtractProgress.tsx
    │   │       │   │   ├── CandidateList.tsx
    │   │       │   │   ├── CandidateItem.tsx
    │   │       │   │   ├── CandidateEditSheet.tsx
    │   │       │   │   ├── CandidateMapPreview.tsx
    │   │       │   │   └── BulkSaveBar.tsx
    │   │       │   ├── _lib/
    │   │       │   │   ├── candidateSelection.ts   # 선택·수정·중복 처리 순수 로직
    │   │       │   │   └── candidateSelection.test.ts
    │   │       │   └── _api/
    │   │       │       ├── dto.ts
    │   │       │       ├── mapper.ts
    │   │       │       ├── importApi.ts
    │   │       │       └── queries.ts              # 추출 작업 상태 polling
    │   │       │
    │   │       ├── plans/
    │   │       │   ├── page.tsx                    # 일정 목록 (예정 / 지난 일정)
    │   │       │   ├── loading.tsx
    │   │       │   ├── _components/
    │   │       │   │   └── PlanListSection.tsx
    │   │       │   ├── new/
    │   │       │   │   ├── page.tsx                # 날짜·제목 입력 → 생성 후 /plans/[planId]로 이동
    │   │       │   │   └── _components/NewPlanForm.tsx
    │   │       │   └── [planId]/                   # 일정 상세 · 편집 · 점검
    │   │       │       ├── page.tsx
    │   │       │       ├── loading.tsx
    │   │       │       ├── not-found.tsx
    │   │       │       ├── _components/
    │   │       │       │   ├── PlanEditor.tsx
    │   │       │       │   ├── PlanTimeline.tsx
    │   │       │       │   ├── StopItem.tsx
    │   │       │       │   ├── SavedPlacePickerSheet.tsx
    │   │       │       │   ├── RouteMap.tsx
    │   │       │       │   ├── TravelTimeBadge.tsx
    │   │       │       │   ├── PlanCheckPanel.tsx      # (2차)
    │   │       │       │   └── WeatherBadge.tsx        # (3차)
    │   │       │       ├── _hooks/
    │   │       │       │   ├── usePlanEditor.ts
    │   │       │       │   └── useTravelTimes.ts
    │   │       │       └── _lib/
    │   │       │           ├── planEditorReducer.ts
    │   │       │           └── planEditorReducer.test.ts
    │   │       │
    │   │       ├── users/[username]/               # 프로필 (공개, SEO)
    │   │       │   ├── page.tsx                    # ?tab=posts|collections|map
    │   │       │   ├── loading.tsx
    │   │       │   ├── not-found.tsx
    │   │       │   ├── _components/
    │   │       │   │   ├── ProfileHeader.tsx
    │   │       │   │   ├── ProfileTabs.tsx
    │   │       │   │   └── UserList.tsx            # followers/following 공용 → 공통 부모에 위치
    │   │       │   ├── followers/page.tsx
    │   │       │   └── following/page.tsx
    │   │       │
    │   │       ├── notifications/                  # 앱 안 알림 (#319)
    │   │       │   ├── page.tsx
    │   │       │   ├── NotificationsScreen.tsx     # 목록 · 무한 스크롤 · 누르면 읽음 · 모두 읽음
    │   │       │   └── _lib/notificationText.ts    # type → 문구 · 이동 경로 (순수 함수, 테스트 옆에)
    │   │       │
    │   │       └── settings/
    │   │           ├── page.tsx                    # 설정 메뉴
    │   │           ├── visibility/                 # 새 게시물 · 컬렉션의 기본 공개 범위 (#482, entities/user의 useDefaultVisibility)
    │   │           ├── location/                   # 위치 권한 상태 · 지도를 열 때 내 위치로 이동 (#482, (main)/_lib/locationPreference)
    │   │           └── profile/
    │   │               ├── page.tsx
    │   │               └── _components/ProfileEditForm.tsx
    │   │
    │   ├── widgets/                        # ── 여러 페이지에서 똑같이 조합되는 UI 블록 (현재 1개)
    │   │   └── feed-card/
    │   │       ├── index.ts
    │   │       └── FeedCard.tsx            # FeedCardView + LikeButton + SavePlaceButton 조합
    │   │
    │   ├── features/                       # ── 여러 페이지에서 재사용하는 사용자 행동
    │   │   ├── save-place/                 # "찜" → 내 지도에 저장 → 컬렉션 담기(선택, #548)
    │   │   │   ├── index.ts
    │   │   │   ├── SavePlaceButton.tsx
    │   │   │   ├── SaveToCollectionSheet.tsx
    │   │   │   └── useSavePlace.ts
    │   │   ├── like-feed/
    │   │   │   ├── index.ts
    │   │   │   ├── LikeButton.tsx
    │   │   │   └── useLikeFeed.ts
    │   │   ├── follow-user/
    │   │   │   ├── index.ts
    │   │   │   ├── FollowButton.tsx
    │   │   │   └── useFollowUser.ts
    │   │   ├── place-search/
    │   │   │   ├── index.ts
    │   │   │   ├── PlaceSearchInput.tsx
    │   │   │   ├── PlaceSearchResults.tsx
    │   │   │   └── usePlaceSearch.ts
    │   │   ├── create-custom-place/        # 좌표로 내 장소를 만들고 저장
    │   │   │   ├── index.ts
    │   │   │   └── CustomPlaceFlow.tsx
    │   │   └── report-content/             # 게시물 · 댓글 신고 (POST /reports). 지금은 댓글 ⋯ 메뉴에서 씀
    │   │       ├── index.ts
    │   │       ├── ReportSheet.tsx         # 사유 고르기 + 자세한 내용(기타만 필수, 500자)
    │   │       ├── reportApi.ts
    │   │       └── reportRules.ts          # 사유 목록 · 내용 검사 (순수 함수, 테스트 옆에)
    │   │
    │   ├── entities/                       # ── 도메인 모델 + API 계약 + 표시 전용 UI
    │   │   ├── user/
    │   │   │   ├── index.ts
    │   │   │   ├── model.ts
    │   │   │   ├── api/                    # dto.ts, mapper.ts, userApi.ts, queries.ts
    │   │   │   └── ui/                     # UserAvatar.tsx, UserRow.tsx
    │   │   ├── place/
    │   │   │   ├── index.ts
    │   │   │   ├── model.ts                # Place, SavedPlace, PlaceCategory, BusinessHours
    │   │   │   ├── categories.ts           # 카테고리 → 핀 색상·아이콘 매핑
    │   │   │   ├── businessHours.ts        # 영업 여부·휴무일 판정 (순수 함수)
    │   │   │   ├── businessHours.test.ts
    │   │   │   ├── api/
    │   │   │   └── ui/                     # PlaceCard.tsx, PlacePin.tsx, CategoryIcon.tsx
    │   │   ├── place-submission/           # 장소 제보. 공개 Place와 별개. 목록 응답은 배열
    │   │   │   ├── index.ts
    │   │   │   ├── model.ts                # PlaceSubmission, PlaceSubmissionStatus, PlaceSubmissionSubmitter
    │   │   │   └── api/                    # dto.ts, mapper.ts, mapper.test.ts, placeSubmissionApi.ts, queries.ts
    │   │   ├── feed/
    │   │   │   ├── index.ts
    │   │   │   ├── model.ts
    │   │   │   ├── api/
    │   │   │   └── ui/                     # FeedCardView.tsx, SponsoredBadge.tsx
    │   │   ├── collection/
    │   │   │   ├── index.ts
    │   │   │   ├── model.ts
    │   │   │   ├── api/
    │   │   │   └── ui/                     # CollectionCard.tsx
    │   │   ├── notification/               # 앱 안 알림 (#319). 알림 화면과 홈 종 아이콘이 씀
    │   │   │   ├── index.ts
    │   │   │   ├── model.ts                # AppNotification, NotificationType
    │   │   │   └── api/                    # dto · mapper · keys · notificationApi · queries · cache(읽음 반영) · realtime
    │   │   └── plan/
    │   │       ├── index.ts
    │   │       ├── model/                  # 로직이 많아서 폴더로 분리 (다른 엔티티는 model.ts 한 파일)
    │   │       │   ├── types.ts            # Plan, PlanStop, TimelineEntry, PlanWarning
    │   │       │   ├── reorder.ts          # 순서 변경 (고정 일정 규칙 포함)
    │   │       │   ├── timeline.ts         # 시간표 계산
    │   │       │   ├── validate.ts         # 휴무일·영업시간·이동 시간 점검
    │   │       │   ├── optimize.ts         # (2차) 동선 최적화
    │   │       │   └── *.test.ts
    │   │       └── api/
    │   │
    │   └── shared/                         # ── 도메인을 모르는 범용 코드
    │       ├── ui/                         # Button, Input, Textarea, Select, Modal, BottomSheet,
    │       │                               # Tabs, Avatar, Badge, Chip, Toast, Skeleton, Spinner,
    │       │                               # EmptyState, ImageGrid, VisibilitySelect
    │       ├── map/                        # 지도 컴포넌트 (카카오 SDK 경계)
    │       │   ├── index.ts
    │       │   ├── types.ts                # LatLng, Bounds, MapViewport
    │       │   ├── Map.tsx
    │       │   ├── MapMarker.tsx
    │       │   ├── MarkerCluster.tsx
    │       │   └── naver/                  # 네이버 SDK를 아는 유일한 폴더
    │       ├── api/
    │       │   ├── http.ts                 # fetch 래퍼 (서버/브라우저 공용)
    │       │   ├── errors.ts               # ApiError
    │       │   ├── sessionHint.ts          # 로그인 상태 표시 쿠키로 요청 전 재발급 판단 (#332)
    │       │   ├── pagination.ts           # Paginated<T>, CursorPage<T>
    │       │   └── queryClient.ts
    │       ├── auth/
    │       │   ├── authApi.ts              # logout (재발급은 http.ts가 401일 때 처리)
    │       │   ├── socialProviders.ts      # KAKAO · GOOGLE, 로그인 시작 주소
    │       │   ├── SocialLogo.tsx          # 제공자 로고 (public/icons)
    │       │   ├── session.server.ts       # 서버에서 세션 쿠키 읽기 (server-only)
    │       │   └── SessionProvider.tsx     # 현재 사용자 읽기 전용 Context
    │       ├── lib/                        # date.ts, time.ts, geo.ts(거리), cn.ts
    │       └── config/
    │           ├── env.ts                  # 환경변수 검증 (zod)
    │           ├── routes.ts               # 라우트 경로 상수. 제보 관리 /admin/place-submissions, /admin/place-submissions/[id]
    │           └── visibility.ts           # 공개 / 팔로워 공개 / 비공개 (플랫폼 공통 정책)
    │
    ├── .env.local.example
    ├── eslint.config.mjs                   # 계층 의존 규칙 포함
    ├── next.config.ts                      # /api/* → 백엔드(또는 mock) rewrites
    ├── tsconfig.json                       # paths: "@/*" → "src/*"
    ├── vitest.config.ts
    └── package.json
```

---

## 4. 각 계층과 디렉터리의 역할

| 계층 | 넣는 것 | 넣지 않는 것 | 언제 만드나 |
| --- | --- | --- | --- |
| **`app/`** | 라우트(`page`, `layout`, `loading`, `error`, `not-found`), 그 라우트에서만 쓰는 컴포넌트·훅·로직·API(`_components`, `_hooks`, `_lib`, `_api`), **여러 feature를 조합하는 일** | 두 개 이상의 서로 다른 라우트 영역에서 쓰는 코드 | 항상 |
| **`widgets/`** | 여러 페이지에서 **같은 방식으로** 반복 조합되는 UI 블록 (엔티티 UI + 여러 feature) | 한 페이지에서만 쓰는 조합 (→ 페이지 `_components`) | 같은 조합이 두 번째 페이지에 필요해질 때 |
| **`features/`** | 여러 페이지에서 쓰는 **사용자 행동** 하나 (찜하기, 좋아요, 팔로우, 장소 검색). UI + 상태 변경 로직 | 한 페이지 전용 기능, 다른 feature를 import하는 코드 | 같은 행동이 두 번째 라우트 영역에 필요해질 때 |
| **`entities/`** | 도메인 모델 타입, API 함수·DTO·mapper·queryOptions, 도메인 순수 로직, 표시 전용 UI | 데이터 변경을 일으키는 UI(→ features), 페이지별 화면 로직 | 백엔드 리소스가 여러 페이지에서 쓰일 때 |
| **`shared/`** | 도메인을 모르는 UI, 지도, HTTP 클라이언트, 세션, 유틸, 설정 | `Place`, `Post` 같은 도메인 타입을 import하는 코드 | 처음부터 (단, 실제로 쓰는 것만) |

### 세부 디렉터리

| 위치 | 역할 |
| --- | --- |
| `app/**/_components` | 그 라우트(와 하위 라우트) 전용 컴포넌트. `_`로 시작하는 폴더는 Next.js 라우팅에서 제외됨 |
| `app/**/_hooks` | 그 라우트 전용 훅. **파일이 2개 이상일 때만** 폴더 생성, 하나면 `_components` 안에 둬도 됨 |
| `app/**/_lib` | 그 라우트 전용 순수 로직 (React import 금지). 테스트 파일을 바로 옆에 둠 |
| `app/**/_api` | 그 라우트에서만 쓰는 백엔드 리소스의 API·DTO·mapper (예: 댓글, 링크 추출) |
| `entities/*/model.ts` | 프론트 도메인 모델. 컴포넌트는 이 타입만 사용 |
| `entities/*/api/dto.ts` | 백엔드 응답 형태 그대로. **`api/` 폴더 밖으로 export하지 않음** |
| `entities/*/api/mapper.ts` | DTO ↔ 도메인 모델 변환 |
| `entities/*/api/*Api.ts` | 실제 HTTP 호출. 반환값은 항상 도메인 모델 |
| `entities/*/api/queries.ts` | TanStack Query의 query key + `queryOptions`. **커스텀 훅으로 감싸지 않음** |
| `entities/*/ui` | props를 받아 그리기만 하는 컴포넌트. 데이터 조회·변경 금지. 행동 버튼은 `actions` 같은 slot으로 받음 |
| `shared/map/naver` | 네이버 SDK 로딩, 좌표 변환, 실제 지도 구현 |
| `mocks/` | 개발·테스트용 가짜 API. `src` 밖에 있어서 앱 번들에 포함되지 않음. **`src`와 서로 import하지 않음**(8.6) |

### 왜 이 계층들만 쓰는가

- **`pages` 계층(FSD)은 만들지 않음:** Next.js의 `app/`이 그 역할을 함. 두 개를 두면 페이지 코드가 두 곳으로 나뉨.
- **`processes` 계층은 만들지 않음:** FSD에서도 사용을 권장하지 않으며, 여러 단계 흐름(링크 가져오기)은 한 페이지 안에서 끝남.
- **`widgets`는 남김:** `FeedCard`(엔티티 UI + 좋아요 + 찜)가 피드·프로필·장소 상세·탐색 네 곳에서 똑같이 쓰임. 각 페이지에서 따로 조합하면 카드 하나를 바꿀 때 네 곳을 고쳐야 함.
- **`entities`는 남김:** feature끼리 import하지 않으려면, 여러 feature가 함께 쓰는 모델·API를 둘 아래 계층이 필요함.

---

## 5. 계층 및 Feature 간 의존성 규칙

### 의존 방향

```
app  ──▶  widgets  ──▶  features  ──▶  entities  ──▶  shared
 │           │              │               ▲
 └───────────┴──────────────┴───────────────┘   (위 계층은 아래 계층 어디든 import 가능)
```

**위 계층만 아래 계층을 import할 수 있습니다.** 반대 방향은 금지합니다.

### import 허용표

| import 하는 쪽 ↓ / 대상 → | app | widgets | features | entities | shared |
| --- | :-: | :-: | :-: | :-: | :-: |
| **app** | 라우트 규칙 ※1 | ✅ | ✅ | ✅ | ✅ |
| **widgets** | ❌ | ❌ | ✅ | ✅ | ✅ |
| **features** | ❌ | ❌ | ❌ **(다른 feature 금지)** | ✅ | ✅ |
| **entities** | ❌ | ❌ | ❌ | ⚠️ ※2 | ✅ |
| **shared** | ❌ | ❌ | ❌ | ❌ | ✅ |

※1 **라우트 간 규칙:** 어떤 라우트의 `_components`·`_lib` 등은 **그 라우트와 하위 라우트만** import할 수 있습니다. 형제 라우트끼리는 서로의 `_` 폴더를 import하지 않습니다. 둘 다 필요하면 가장 가까운 공통 부모로 옮깁니다.
- 예: `followers/page.tsx`와 `following/page.tsx`가 함께 쓰는 `UserList` → `users/[username]/_components/`

※2 **엔티티 간 참조:** 타입과 순수 함수에 한해, **정해진 방향으로만** 다른 엔티티의 공개 API를 import할 수 있습니다. 순환은 금지합니다.

```
feed ──▶ user, place
collection ──▶ user, place
plan ──▶ place
conversation ──▶ user, place
```

다른 엔티티의 **API 함수**(요청을 보내는 함수)는 부르지 않습니다. 필요하면 위 계층이 조합해서 함수로 넘깁니다.
- 예: 채팅 사진 업로드. `conversation`은 `media`를 import하지 않고, 대화방 화면(`ChatScreen`)이 `uploadPhoto(file, "MESSAGE")`를 `useSendMessage(id, uploadImage)`로 넘깁니다 (#230).

### feature끼리 조합해야 할 때

feature A가 feature B를 import하지 않습니다. **조합은 위 계층에서 합니다.**

```tsx
// ❌ features/like-feed 안에서 features/save-place를 import
// ✅ widgets/feed-card/FeedCard.tsx에서 조합
<FeedCardView feed={feed} actions={<><LikeButton feedId={feed.id} /><SavePlaceButton place={feed.place} /></>} />
```

조합이 한 페이지에서만 일어나면 widget을 만들지 않고 그 페이지의 `_components`에서 조합합니다 (예: `map/_components/MapSearch.tsx`가 `place-search`와 `save-place`를 조합).

### 공개 API(`index.ts`) 적용 범위

| 위치 | 규칙 |
| --- | --- |
| `widgets/*`, `features/*`, `entities/*` | **슬라이스마다 `index.ts` 필수.** 밖에서는 `@/entities/place`처럼 index로만 import. `@/entities/place/api/mapper` 같은 내부 경로 import 금지 |
| 슬라이스 내부 | 상대 경로 import. 자기 자신의 index를 import하지 않음 (순환 방지) |
| `shared/map` | 카카오 구현을 숨겨야 하므로 `index.ts` 사용 |
| `shared/ui`, `shared/lib` 등 나머지 shared | **index 없이 파일 경로로 import** (`@/shared/ui/Button`). 큰 barrel 파일은 클라이언트 번들을 키우고 순환 의존을 만들기 쉬움 |
| `app/` | index 만들지 않음 |
| 서버 전용 코드 | `*.server.ts` 파일은 `import 'server-only'`로 시작. **`index.ts`에서 다시 export하지 않음.** 서버 전용 export가 필요한 슬라이스는 별도 `server.ts` 진입점을 둠 |

`index.ts`에는 **밖에서 실제로 쓰는 것만** export합니다. DTO와 mapper는 export하지 않습니다.
예외: ※2 방향(feed·collection·conversation → user·place, plan → place)의 엔티티가 응답 안에 포함된 다른 엔티티를 변환할 때 필요한 DTO 타입과 mapper(`PlaceDto`·`toPlace`, `UserDto`·`toUser` 등)는 export합니다. 중첩 객체 변환을 엔티티마다 따로 구현하지 않기 위해서입니다.

### 규칙 강제 방법

- `eslint-plugin-boundaries`로 계층 간 import 방향 검사
- `no-restricted-imports`로 슬라이스 내부 경로(`@/entities/*/*`) import 금지
- `naver` / `kakao` 등 지도 SDK 전역 객체 사용은 `shared/map/{provider}/**`에서만 허용
- 서버 전용 모듈은 `server-only` 패키지로 클라이언트 import 시 빌드 실패

---

## 6. 페이지 전용 코드와 재사용 코드의 배치 기준

### 승격 사다리

새 코드는 **가장 좁은 범위에서 시작**하고, 실제로 두 번째 사용처가 생겼을 때 한 단계씩 올립니다.

```
① 그 페이지의 _components / _lib          (한 라우트에서만 사용)
        │  형제 라우트에서도 필요해짐
        ▼
② 공통 부모 라우트의 _components            (같은 라우트 영역 안에서 공유)
        │  다른 라우트 영역에서도 필요해짐
        ▼
③ features/ (행동)  ·  widgets/ (조합 블록)  ·  entities/ (모델·API·표시 UI)
        │  도메인과 무관해짐
        ▼
④ shared/
```

### 판단 순서

1. **도메인을 전혀 모르는가?** (버튼, 바텀시트, 날짜 포맷) → `shared/`
2. **백엔드 리소스의 모델·API·표시 전용 UI인가?** → 여러 페이지에서 쓰면 `entities/`, 한 페이지에서만 쓰면 그 페이지의 `_api/`
3. **사용자 행동(상태를 바꾸는 것)인가?** → 두 개 이상의 라우트 영역에서 쓰면 `features/`, 아니면 페이지 `_components`
4. **여러 entity·feature를 조합한 블록인가?** → 두 개 이상의 페이지에서 같은 방식으로 쓰면 `widgets/`, 아니면 페이지 `_components`
5. **그 외** → 페이지 `_components` / `_lib`

### 지금 각 위치에 있는 코드와 그 근거

| 코드 | 사용처 | 위치 |
| --- | --- | --- |
| `PlanEditor` 및 하위 컴포넌트 | `/plans/[planId]`만 | 페이지 `_components` |
| 링크 가져오기 화면 전체 | `/import`만 | 페이지 `_components`, `_api` |
| `CommentSection`, 댓글 API | `/posts/[postId]`만 | 페이지 `_components`, `_api` |
| `CollectionForm` | `/collections/new`, `/collections/[collectionId]/edit` | 공통 부모 `collections/_components` |
| `AddPlacesSheet`, 담을 장소 거르기(`addablePlaces`) | `/collections/[collectionId]`만 (#146) | 페이지 `_components`, `_lib` |
| 끌어서 순서 바꾸는 목록(`SortableList`) · 순서 계산(`order`: `applyOrder` · `isSameOrder` · `moveId`) | 컬렉션 상세 장소 순서(#146), 내 컬렉션 순서(#585) | `shared/ui/SortableList`, `shared/lib/order` |
| 내 컬렉션 순서 변경(`CollectionOrderEditor`, `PUT /collections/reorder`) | 컬렉션 탭(`/collections`), 내 프로필 컬렉션 탭 (#585) | `features/reorder-collections` |
| 공개 범위 필터 중 순서 합치기(`mergeVisibleOrder`) | 내 프로필 컬렉션 탭만 (#585) | 페이지 `users/[username]/_lib` |
| 판매 버전 API(`versionApi` · DTO · mapper) · 영업시간 표시(`businessHours`) | `/collections/[collectionId]/versions`, `/versions/[versionNo]`만 (#290 · #291) | 공통 부모 `versions/_api`, `versions/_lib` (관리자 장소의 영업시간 함수는 형제 라우트라 쓰지 않음) |
| `UserList` | followers, following | 공통 부모 `users/[username]/_components` |
| `AppHeader`, `BottomTabBar`, `LogoutButton` | `(main)` 레이아웃, settings | `(main)/_components` |
| `SubmitPlaceHint`, 안내 고르기(`submissionHint`) | 내 지도 장소 카드, 장소 상세 (#524) | `(main)/_components`, `(main)/_lib` |
| `FeedCard` (조합) | feed, users/[username], places/[placeId], explore | `widgets/feed-card` |
| `SavePlaceButton` | FeedCard, 장소 상세, 컬렉션 상세, 지도, 탐색 | `features/save-place` |
| `FollowButton` | 프로필, 팔로워 목록, 탐색 크리에이터, 게시물 상세 | `features/follow-user` |
| `requestBlockChange` · `withBlocked` · `isAlreadyBlockState` (차단 · 해제), `useBlockUser` · `BlockUserSheet` · `UnblockUserSheet` · `UnblockButton` (확인 창 · 버튼, #256) | 프로필 ⋯ 메뉴 · 차단 해제 버튼, 설정 차단 목록, 1:1 대화방 | `features/block-user` |
| `LikeButton` | FeedCard, 게시물 상세 | `features/like-feed` |
| `ReportSheet` (게시물 · 댓글 신고) | 댓글 시트의 남의 댓글 ⋯ 메뉴 (피드 · 프로필 · 게시물 상세 등 PostCard를 쓰는 모든 화면) | `features/report-content` |
| 이 기기에서 푸시 받기 · 등록 해제 (`ThisDevicePushCard` · `PushDeviceSync` · `unregisterThisDevice`, #383) | 푸시 알림 설정 · 디바이스 관리, 회원 화면 공통 레이아웃(`(main)/layout.tsx`), 로그아웃(설정 메뉴의 로그아웃 · 모든 기기에서 로그아웃, 약관 재동의) | `features/push-device` |
| 웹 푸시(Firebase SDK) · 기기 이름 | `features/push-device` | `shared/push` (8.11) |
| 장소 검색 | 게시물 작성(장소 태그), 지도, 링크 추출 후보 수정 | `features/place-search` |
| 영업시간 판정 | 장소 상세, 일정 점검 | `entities/place/businessHours.ts` |
| 일정 계산·검증 | 일정 편집, 일정 공유 화면(2차) — 9.3 참고 | `entities/plan/model` |
| 지도 컴포넌트 | 지도, 컬렉션, 일정, 링크 가져오기, 장소 상세, 커스텀 장소 | `shared/map` |

관리자 사용자 제재·게시물 관리의 현재 API 계약은 `common_blueprint.md` 5.8을 기준으로 합니다. `/admin` 공통 모델은 `_lib/models.ts`, DTO·변환·호출·캐시는 `_api`에 두며 형제 라우트의 `_` 폴더를 서로 import하지 않습니다. 사용자 검색·필터와 콘텐츠 검색·탭은 URL에 보존하고, 유효한 모든 제재에 `sanctionId`별 해제를 제공합니다. `isCreator: null`은 확인 불가, 탈퇴 상태는 원본으로 표시합니다. 콘텐츠 `link: null`은 링크를 만들지 않으며 컬렉션 탭은 연동 준비 안내만 표시하고 조회·변경 API를 호출하지 않습니다. 사유는 Unicode 공백과 코드 포인트 기준으로 검증하고, mutation 진행 중 중복 입력·시트 닫기를 제한합니다. 이 구현 방향의 팀 전체 합의·외부 API 명세 공유는 아직 미완료입니다.

**관리자 역할 (#502).** 역할은 `SUPER_ADMIN`(최고 관리자) · `OPERATOR`(관리자) · `STAFF`(스태프)이고, 권한표는 `common_blueprint.md` 5.28과 `admin/_lib/permissions.ts`(`can` · `canManage` · `canOpen`)가 같습니다. 백엔드 `AdminPermission`을 바꾸면 이 파일과 `mocks/lib/adminRoles.ts`도 같이 고칩니다.
- `AdminShell`은 역할이 열 수 없는 메뉴와 빈 묶음을 숨기고, 주소로 직접 들어와도 본문 대신 `이 메뉴를 볼 권한이 없어요`를 보여 줍니다. 배지(`useAdminBadges(role)`)도 열 수 없는 메뉴의 API는 부르지 않습니다.
- 홈(`AdminHome`)은 통계 권한이 없는 스태프에게 대시보드 대신 처리할 일(신고 · 제보 · 회원 · 콘텐츠) 목록을 보여 줍니다.
- 스태프에게는 영구 정지 선택지(`sanctionTypesFor(role)`)와 제재 해제 버튼을 숨깁니다.
- `/admin/accounts`(목록, 상태 탭은 URL `status`)와 `/admin/accounts/[adminId]`(정보 · 정지 · 해제 · 역할 변경 · 비밀번호 초기화 · 삭제, 그 관리자가 한 작업은 URL `page`)입니다. 작업 이름은 감사 기록과 같은 `admin/_lib/auditLabels.ts`를 씁니다. 관리 버튼은 응답의 `manageable` · `roleChangeable`로만 그립니다.
- `/admin/access-logs`(접속 기록, 조건 · 쪽은 URL)와 `/admin/ip-blocks`(차단 중 · 끝난 차단 탭)는 최고 관리자 · 관리자만 엽니다. API · 캐시는 `admin/_api/accessApi.ts`, 표는 `_components/AccessLogTable.tsx`, 차단 시트는 `_components/BlockIpSheet.tsx`(접속 기록 · 계정 상세에서 IP를 채워 엶)로 공통 부모에 둡니다. 해제 버튼은 응답의 `releasable`로만 그립니다. 관리자 계정 상세에도 그 사람의 접속 기록(URL `accessPage`)이 있습니다.

### 앞으로 생길 승격 후보 (지금 만들지 않음)

| 후보 | 승격 조건 |
| --- | --- |
| `features/visit-status` (방문 예정/완료 토글) | 2차에 지도 시트·장소 상세·컬렉션 목록에서 함께 쓰일 때 |
| `features/share-link` | 컬렉션에 이어 일정 공유(2차)에서도 필요할 때 |
| `widgets/place-sheet` | 지도와 컬렉션 상세의 장소 바텀시트가 같은 구성이 될 때 |
| `features/purchase-collection` | 유료 컬렉션(3차)이 컬렉션 상세와 크리에이터 페이지 양쪽에 생길 때 |
| `widgets/feed-list` | 피드·프로필·장소 상세의 게시물 목록이 같은 무한 스크롤 구성이 될 때 |
| `shared/ui` 착지 · 파동 효과 (`app/_components/splash/PinDropRipple`) | 찜하기 버튼 등 스플래시 밖에서 같은 효과를 쓸 때 |

### 승격·강등 절차

- 승격은 **기능 변경 없이 파일 이동만 하는 PR**로 분리합니다 (리뷰가 쉬움).
- 예상만으로 미리 올리지 않습니다. "나중에 쓸 것 같다"는 승격 근거가 아닙니다.
- 위로 올린 코드가 결국 한 곳에서만 쓰이게 되면 다시 페이지로 내립니다.

---

## 7. Server / Client Component 구분 기준

### 기본 원칙

| 규칙 | 내용 |
| --- | --- |
| `page.tsx`, `layout.tsx` | **항상 Server Component.** `'use client'`를 붙이지 않음 |
| 데이터 조회 | 페이지(Server)에서 `entities/*/api`로 조회 → 직렬화 가능한 도메인 모델을 props로 전달 |
| `'use client'` | **트리의 말단에만.** 상태, 이벤트 핸들러, effect, 브라우저 API, 지도 SDK, 드래그, TanStack Query 훅이 필요한 컴포넌트 |
| 경계 | Client Component 안에 서버 데이터가 필요하면 부모(Server)가 props로 넘김. Client에서 서버 전용 모듈 import 금지 |

### 어떤 쪽으로 만들까

| Server Component | Client Component |
| --- | --- |
| 게시물 본문, 장소 정보, 프로필 소개, 컬렉션 설명 | 좋아요·찜·팔로우 버튼 |
| 영업시간 표, 정적인 목록 | 무한 스크롤 목록 |
| 메타데이터(`generateMetadata`) | 지도 전체 (`shared/map`은 모두 Client) |
| 빈 상태 안내, 레이아웃 뼈대 | 폼, 드래그 앤 드롭, 바텀시트, 탭 전환 |

### 서버 전용 / 브라우저 전용 코드의 경계

| 종류 | 위치 · 규칙 |
| --- | --- |
| 서버 전용 | `*.server.ts` + `import 'server-only'`. 예: `shared/auth/session.server.ts` (쿠키 읽기) |
| 서버 전용 환경변수 | `API_INTERNAL_URL` 등 `NEXT_PUBLIC_` 접두사 없는 변수. `shared/config/env.ts`에서만 읽음 |
| 브라우저 전용 | 카카오 SDK, `window`, `IntersectionObserver` → Client Component나 `useEffect` 안에서만 |
| 공용 | `entities/*/api` 함수, `shared/api/http.ts` — 서버·브라우저 양쪽에서 동작 |

### 라우트별 loading / error / not-found

| 파일 | 사용 기준 |
| --- | --- |
| `loading.tsx` | 서버에서 데이터를 가져오는 라우트마다 둠. 실제 레이아웃과 비슷한 스켈레톤 |
| `error.tsx` | `(main)/error.tsx` 하나로 시작. 특정 라우트가 다른 복구 방법(재시도 버튼 등)이 필요할 때만 추가 |
| `not-found.tsx` | `[id]` 동적 라우트마다 둠. API가 404를 주면 페이지에서 `notFound()` 호출 |
| `global-error.tsx` | 루트 레이아웃 자체가 실패할 때 |

`error.tsx`는 **렌더링 중 오류만** 잡습니다. Client에서 TanStack Query로 가져온 데이터의 오류는 그 컴포넌트에서 직접 처리하고, 변경(mutation) 실패는 토스트로 알립니다.

### 공개 페이지와 SEO

공유 링크로 열릴 수 있는 페이지는 **로그인 없이 볼 수 있어야** 합니다.

| 공개 | 로그인 필요 (`proxy.ts`에서 `/login`으로) |
| --- | --- |
| `/`, `/login`, `/signup`, `/terms/[type]`, `/account/restore`(탈퇴 취소 쿠키) | `/feed`, `/map`, `/import`, `/plans/**`, `/terms/consent` |
| `/posts/[postId]` (공개 범위 준수) | `/posts/new`, `/collections`, `/collections/new` |
| `/places/[placeId]` | `/places/custom/new`, `/notifications`, `/settings/**` |
| `/collections/[collectionId]` (공개 컬렉션) | |
| `/users/[username]`, `/explore` | `/tags/**`, `/creator/**`, `/checkout/**`, `/purchases/**` |
| | `/admin/**` (관리자 계정만. 역할별로 열 수 있는 메뉴가 다름, 아래 「관리자 역할」) |

- 공개 페이지는 `generateMetadata`로 제목·설명·OG 이미지를 설정합니다.
- 로그인하지 않은 사용자가 찜 같은 행동을 누르면 로그인 화면으로 보냅니다 (feature 컴포넌트에서 처리).
- 비공개 게시물·컬렉션은 백엔드가 403/404를 주고, 프론트는 `notFound()`로 처리합니다. **권한 판단은 백엔드가 담당**하고 프론트는 그 결과를 표시만 합니다.

---

## 8. 상태 관리 및 API 연동 규칙

### 8.1 상태 종류별 위치

| 상태 | 예 | 위치 · 도구 |
| --- | --- | --- |
| 서버 상태 (화면에 한 번 표시) | 장소 정보, 게시물 본문, 프로필 소개 | Server Component에서 조회 → props |
| 서버 상태 (클라이언트에서 다시 조회·변경) | 피드 무한 스크롤, 좋아요, 찜, 내 컬렉션 목록 | TanStack Query |
| URL 상태 | 지도 필터, 프로필 탭, 검색어 | `searchParams` (새로고침·공유해도 유지되고 서버에서도 읽을 수 있음) |
| 지역 UI 상태 | 바텀시트 열림, 선택된 마커 | `useState` (그 컴포넌트 안) |
| 복잡한 지역 상태 | 일정 편집 | `useReducer` + 순수 reducer (페이지 `_lib`) |
| 폼 상태 | 게시물 작성, 컬렉션 생성 | React Hook Form + Zod (폼 옆에 스키마) |
| 세션 (현재 사용자) | 로그인 사용자 정보 | 서버에서 쿠키로 조회 → `SessionProvider`(Context)로 읽기 전용 전달 |
| 전역 클라이언트 상태 | — | Zustand (**초기 0개**) |

### 8.2 Zustand 도입 조건

다음을 **모두** 만족할 때만 store를 만듭니다.
1. 서버 데이터가 아니다 (서버 데이터는 TanStack Query 담당).
2. URL로 표현하기 어렵다.
3. 페이지를 이동해도 유지되어야 하고, 서로 관련 없는 여러 컴포넌트가 함께 읽고 쓴다.

예상되는 첫 사용처: **이미지 업로드 진행 큐** (게시물 작성 후 다른 페이지로 이동해도 업로드 진행률이 보여야 하는 경우).
store를 만들면 그 store를 쓰는 기능 옆에 둡니다. 여러 기능이 쓰는 경우에만 `shared/`에 둡니다.
토스트는 `shared/ui/Toast` 내부에서 처리하고, 앱 코드는 `toast()` 함수만 호출합니다 (store를 드러내지 않음).

### 8.3 TanStack Query 사용 기준

| 사용함 | 사용하지 않음 |
| --- | --- |
| 무한 스크롤 (피드, 장소별 게시물) | 서버에서 한 번 그리고 클라이언트에서 바뀌지 않는 데이터 |
| 낙관적 업데이트가 필요한 변경 (좋아요, 찜, 팔로우) | 폼 입력값, 편집 중인 임시 상태 |
| 클라이언트에서 시작하는 조회 (장소 검색, 이동 시간) | 정적 설정값 (카테고리 목록 등) |
| polling (링크 추출 작업 진행 상태) | |
| 같은 데이터를 여러 컴포넌트가 보고 변경 후 함께 갱신되어야 할 때 (내 컬렉션 목록) | |

**서버에서 그리고, 클라이언트에서도 이어서 다루는 데이터** (피드 첫 페이지, 내 지도 장소): 페이지(Server)에서 같은 `queryOptions`로 `prefetchQuery` → `HydrationBoundary`로 전달. 클라이언트에서 같은 key로 이어받습니다.

**query key 관리:** 엔티티마다 `api/queries.ts`에 key와 `queryOptions`를 모읍니다. 변경 후 무효화도 이 key로 합니다.

```ts
// entities/place/api/queries.ts
export const savedPlaceKeys = {
  all: ['saved-places'] as const,
  list: (filter: SavedPlaceFilter) => [...savedPlaceKeys.all, 'list', filter] as const,
};
export const savedPlaceQueries = {
  list: (filter: SavedPlaceFilter) =>
    queryOptions({ queryKey: savedPlaceKeys.list(filter), queryFn: () => getSavedPlaces(filter) }),
};

// 사용하는 곳: 엔티티마다 useXxx 훅을 만들지 않고 바로 사용
const { data } = useQuery(savedPlaceQueries.list(filter));
```

**변경(mutation) 방식은 TanStack Query로 통일합니다.** Server Actions는 초기에 사용하지 않습니다.
- 백엔드가 Spring Boot라서 Next 서버를 한 번 더 거치는 이점이 적습니다.
- 두 방식을 섞으면 캐시 무효화 규칙이 두 갈래로 나뉘어 5명이 같은 규칙을 지키기 어렵습니다.
- 변경 후 서버에서 그린 부분도 갱신해야 하면 `router.refresh()`를 호출합니다.

### 8.4 타입 책임 구분

| 타입 | 위치 | 누가 사용 | 바뀌는 이유 |
| --- | --- | --- | --- |
| **API DTO** | `entities/*/api/dto.ts`, 페이지 `_api/dto.ts` | `api/` 폴더 안의 코드만 | 백엔드 계약 변경 |
| **도메인 모델** | `entities/*/model.ts` | 모든 계층 | 프론트 요구사항 변경 |
| **UI 전용 타입** | 컴포넌트 파일 안 (props, 화면 표시용 계산값) | 그 컴포넌트 | 화면 변경 |
| **폼 타입** | `z.infer<typeof schema>` (폼 옆) | 그 폼 | 입력 항목 변경 |
| **범용 타입** | `shared/` (`LatLng`, `Paginated<T>`, `ApiError`) | 모든 계층 | 거의 바뀌지 않음 |

**mapper가 변환 계층입니다.** 백엔드 필드명·형식이 바뀌면 `dto.ts`와 `mapper.ts`만 수정합니다.

```ts
// entities/feed/api/dto.ts — 백엔드 응답 그대로
export interface FeedResponseDto { feedId: number; likeCnt: number; createdAt: string; /* ... */ }

// entities/feed/api/mapper.ts
export const toFeed = (dto: FeedResponseDto): Feed => ({
  id: String(dto.feedId),
  likeCount: dto.likeCnt,
  createdAt: dto.createdAt,
  /* ... */
});

// entities/feed/api/feedApi.ts — 밖으로는 도메인 모델만 반환
export async function getFeed(id: Id): Promise<Feed> {
  return toFeed(await http.get<FeedResponseDto>(`/feeds/${id}`));
}
```

백엔드가 OpenAPI 문서를 제공하면 `openapi-typescript`로 DTO 타입을 생성해서 `dto.ts`가 생성된 타입을 다시 export하게 바꿉니다. 그때도 mapper 밖으로는 영향이 가지 않습니다.

### 8.5 API 연동 구조

```
[브라우저]  Client Component ─▶ entities/*/api ─▶ shared/api/http ─▶ /api/v1/*  ─(Next rewrites)─▶ Spring Boot (또는 mock 서버)
[서버]      page.tsx          ─▶ entities/*/api ─▶ shared/api/http ─▶ API_INTERNAL_URL (쿠키 전달) ─▶ Spring Boot (또는 mock 서버)
```

- **브라우저는 같은 도메인의 `/api/v1/*`로 요청**하고 `next.config.ts`의 rewrites가 백엔드로 전달합니다. CORS 설정이 필요 없고 httpOnly 쿠키를 그대로 쓸 수 있습니다.
- **서버는 백엔드 주소로 직접 요청**하고, 들어온 요청의 쿠키를 함께 전달합니다.
- `shared/api/http.ts`가 이 차이를 숨깁니다. `entities/*/api`는 어느 쪽에서 실행되는지 신경 쓰지 않습니다.
- 백엔드 오류 응답은 `ApiError(status, code, message)`로 바꿔서 던집니다.
  - 페이지(Server): 404 → `notFound()`, 401 → `redirect('/login')`, 그 외 → `error.tsx`
  - Client: `http.ts`가 401을 받으면 `/auth/refresh`를 한 번 보내고(동시에 받은 401은 재발급 하나를 함께 기다리고, 여러 탭 사이는 Web Locks로 한 번에 한 탭만 재발급) 다시 요청합니다. 재발급도 실패하면 `SESSION_EXPIRED`를 던지고, QueryClient 전역 설정이 `/login?error=SESSION_EXPIRED`로 보냅니다. `/auth/*` 경로의 401은 재발급 없이 그대로 돌려줍니다. 단, 로그인이 필요한 `/auth/logout-all`(모든 기기에서 로그아웃, #554)은 회원 경로처럼 재발급합니다(`MEMBER_AUTH_PATHS`). 나머지 오류는 컴포넌트·토스트에서 처리
  - 요청 전 재발급(#332): Access 쿠키는 만료되면 브라우저가 지워서 공개 경로(게시물 · 프로필 등)는 401 대신 404를 줍니다. 그래서 `http.ts`는 회원 경로(`/auth/*` · `/admin/*` 제외) 요청 전에 로그인 상태 표시 쿠키 `pickong_session`(Access 만료 시각)을 읽어, 만료 30초 전부터는 `/auth/refresh`를 먼저 보냅니다(판단은 `shared/api/sessionHint.ts`). 재발급에 실패해도 요청은 그대로 보내고(백엔드가 표시 쿠키를 지워 비로그인으로 이어짐), 기기 시계가 빨라도 요청마다 재발급하지 않도록 같은 탭에서는 60초에 한 번만 시도합니다. 다른 요청이 이미 재발급 중이면 그 결과를 기다렸다가 보내고, 미리 재발급이 실패한 요청은 401을 받아도 다시 재발급하지 않고 `SESSION_EXPIRED`를 던집니다

### 8.6 Mock → 실제 API 전환

- `mocks/`의 핸들러가 **DTO 형태의 응답**을 돌려줍니다. 따라서 mapper까지 실제와 같은 경로로 실행됩니다.
- 개발 시 mock 서버(localhost:4000)를 띄우고, rewrites 대상과 `API_INTERNAL_URL`을 mock 서버로 지정합니다.
- `BACKEND_URL`을 설정하면 기존 실제 API와 관리자 인증·장소 CRUD·사진 발급·확인을 Spring Boot로 보냅니다. `API_BASE_URL`이 Mock을 가리키면 구형 `mock-media` 경로는 계속 Mock으로 전달됩니다. 백엔드 오류는 그대로 표시합니다.
- 기본 모드에서는 관리자 발급·확인·장소 API와 바이너리 PUT, 기존 이미지 GET을 Next rewrites가 Mock으로 전달합니다. Spring에서 발급한 외부 PUT은 브라우저가 저장소로 직접 보냅니다. Next 개발 요청 로그에서 관리자 미디어 PUT 경로만 제외합니다.
- 기본 회원 지도는 Mock입니다. `BACKEND_URL`과 `MEMBER_MAP_BACKEND=1`을 설정하면 `src/proxy.ts`가 지도 GET(`/places`, `/places/representatives`), UUID 상세 GET, 장소 검색 GET(`/places/search`, #430)을 실제 API에 연결합니다. 이 경로들은 장소 id를 주고받으므로 함께 바뀝니다(검색 결과를 눌러 상세를 엶). 화면과 요청 URL은 동일합니다.
- 내 장소 만들기(`POST /places`, #312)는 `GET /places`와 경로가 같아 rewrites로 고를 수 없어서 `src/proxy.ts`가 메서드로 골라 **`BACKEND_URL`만 설정하면** 실제 API로 보냅니다(내 지도 저장 `/saved-places`와 짝). 이때 장소 상세(`GET /places/{UUID}`)는 `MEMBER_MAP_BACKEND=1`이 아니면 Mock이라, 만든 장소의 상세는 Mock에서 404입니다. 같은 이유로 ① 설정 > 직접 등록한 장소는 목록(`GET /me/places`, #506)이 `BACKEND_PATHS`로, 수정(`PATCH /places/{UUID}`, #507)이 `src/proxy.ts`에서 만들기와 같이 **`BACKEND_URL`만 설정하면** 백엔드로 갑니다. 다만 수정 화면은 장소 상세(`GET /places/{UUID}`)를 먼저 불러 `isOwner`를 확인하고 저장 뒤 상세로 이동하므로, 화면 전체 흐름은 `MEMBER_MAP_BACKEND=1`일 때 동작합니다. 삭제(`DELETE /places/{UUID}`, #508)도 수정과 같이 `src/proxy.ts`에서 **`BACKEND_URL`만 설정하면** 백엔드로 갑니다. ② 링크 가져오기의 위치 바로잡기에서 '다른 장소 검색'(`GET /places/search`)은 `MEMBER_MAP_BACKEND=1`이 아니면 Mock이라, 거기서 고른 Mock 장소(`p-momo` 등)를 백엔드 `/saved-places`에 저장하면 400입니다. 분석 결과의 장소(백엔드 UUID)와 지도에서 직접 지정한 장소는 저장됩니다.
- 지도 표시 범위(#300)의 설정(`/me/map-settings`)과 게시물 장소 층(`GET /feeds/places/in-bounds`)도 `BACKEND_PATHS`에 있어 `BACKEND_URL`만 설정하면 실제 API로 갑니다. SYSTEM 장소 층(`GET /places/representatives`, `GET /places?system=true`)은 위 회원 지도 규칙(`MEMBER_MAP_BACKEND`)을 따릅니다. 그래서 `MEMBER_MAP_BACKEND`가 없으면 게시물 장소를 눌러 여는 장소 상세(`GET /places/{UUID}`)는 Mock이라 404입니다.
- 저장 장소(`/saved-places`)와 저장 장소 사진(`/saved-places/{id}/photos/**`)은 `BACKEND_PATHS`에 있어 `BACKEND_URL`만 설정하면 실제 API로 갑니다(#301, `MEMBER_MAP_BACKEND`와 관계없음). 이때 지도 · 검색이 Mock이면 Mock 장소 id를 저장하게 되어 백엔드가 400 · 404로 거절하므로, 실제 장소로 확인할 때는 `MEMBER_MAP_BACKEND=1`을 함께 설정합니다(`.env.local.example`).
- 컬렉션(`/collections`, `/collections/{id}`, 장소 담기 `/collections/{id}/items`, 순서 바꾸기 `/collections/{id}/items/reorder`, 프로필 `/users/{username}/collections`)은 `BACKEND_PATHS`에 있어 `BACKEND_URL`만 설정하면 실제 API로 갑니다(#146 · #352). 담기는 저장 장소(`/saved-places`, 위)에서 고르므로 같은 백엔드끼리 맞습니다. 판매 자격은 `GET /me/creator`의 `status`가 `APPROVED`인지로 봅니다. DTO는 `entities/collection/api/dto.ts`, 변환은 `mapper.ts`입니다. POST의 `price` 누락·null은 무료이고 PUT의 `price` 누락은 기존 가격을 유지하며 `price: null`만 무료 전환입니다. 응답 `saleStatus`는 `FREE` · `PAUSED` · `ON_SALE`이고, 판매 변경 요청은 `PAUSED` · `ON_SALE`만 보냅니다. mapper는 서버의 `isPurchased`, `purchaseId`, `canPurchase`를 사용합니다. 유료 비소유자의 미리보기·잠긴 장소 수와 표지는 서버 응답을 따릅니다. 목록·상세·프로필 카드 쿼리 키에는 요청 회원 ID를 포함합니다. 판매 버전 목록 · 상세(`/collections/{id}/versions`, `/{versionNo}`, #290 · #291)도 `BACKEND_PATHS`에 있습니다. 소유자 전용이라 화면을 떠나면 캐시를 버립니다(`gcTime: 0`). Mock은 결제 승인이 없어 버전이 새로 생기지 않으므로 서연의 `c-photo`에 예전 판매 버전 두 개를 fixture로 둡니다. 별점(`PUT /collections/{id}/rating`)도 `BACKEND_PATHS`에 있습니다. 카드 · 상세 · 프로필의 `ratingAverage` · `ratingCount` · `salesCount`는 유료 컬렉션만 화면에 보여 주고, 상세 `myRating`은 구매를 유지한 사람만 별점 입력(`CollectionRatingPicker`)으로 고칩니다. 점수가 없으면 "별점 없음", 판매가 0이어도 "판매 0"을 보여 줍니다.
- [common 5.22](common_blueprint.md#522-유료-컬렉션-판매와-결제-및-구매)의 `/payments/prepare` · `/payments/confirm` · `/me/payments` · `/me/purchases/**` · `/purchases/{purchaseId}/refunds` · `/admin/refunds/**`는 Mixed에서 `BACKEND_PATHS`를 통해 백엔드로 보냅니다. `BACKEND_URL`이 없으면 `API_BASE_URL`이 Real·Mock 목적지를 정합니다. 백엔드 오류를 Mock으로 우회하지 않습니다. 레거시 `POST /collections/{id}/purchase`와 `/payments/orders`는 409 `COLLECTION_PURCHASE_UNAVAILABLE`로 차단합니다. PG 웹훅은 백엔드가 직접 받습니다.
- 체크아웃과 성공·실패 라우트는 부모의 `checkout/_api/paymentApi`와 `checkout/_lib/paymentFlow`를 사용합니다. `checkout/[collectionId]/_lib/tossCheckout`은 `test_ck` 계열로 Toss 카드 결제창을 열고 서버 prepare의 `orderId`·`amount`·`orderName`을 전달합니다. 구매 버튼은 서버 `canPurchase` 판정을 따르고 중복 준비를 막습니다. 결제 버튼 근처에 “콘텐츠를 열람하면 환불이 어렵습니다.”를 표시합니다.
- 성공·실패 화면은 `useSyncExternalStore`로 pending 주문을 읽습니다. SSR과 hydration 초기에는 null이며 저장소 읽기 실패도 빈 값으로 처리합니다. 성공 화면은 반환된 키·주문·금액을 검증하고 중복 confirm을 막습니다. `APPROVED` 및 유효한 `purchaseId`가 있으면 pending 주문을 정리하고 `purchasePathAfterPayment`로 구매 상세에 이동합니다. 실패 화면도 승인된 구매에는 상세 링크를 제공하고, 미확정 결제는 확인 중으로 안내합니다.
- 구매 목록에서 구매 상세로 이동합니다. 구매 상세의 첫 열람 버튼 근처에 열람과 환불 기한의 관계를 안내합니다. 사용자가 직접 버튼을 눌렀을 때만 `POST …/snapshot/open`을 호출합니다. 중복 클릭을 막고, 성공 시 목록·상세·스냅샷 캐시를 갱신한 뒤 이동합니다. 실패하면 상세에서 오류를 표시합니다. 스냅샷 진입·새로고침·뒤로가기는 GET만 사용합니다. 미열람 응답은 `places` 없이 장소 수와 상세 링크를 보여 줍니다. 장소 카테고리는 `@/entities/place` Public API를 사용합니다. 장소에 구매 당시 사진(`imageUrl`)이 있으면 `Thumb`로 보여 줍니다. 403 `PURCHASE_SNAPSHOT_HIDDEN`(관리자가 숨긴 컬렉션)은 다시 시도 버튼 없이 안내만 보여 주고, 열기 실패 시처럼 구매 캐시를 갱신합니다(#352). Mock도 `hiddenAt`이 있는 컬렉션의 스냅샷을 같은 오류로 막습니다.
- 구매·환불 캐시 키는 서버에서 확인한 회원 ID로 구분합니다. 회원 재확인과 스냅샷 권한 재조회 전에는 기존 콘텐츠를 표시하지 않습니다. 환불 대기·처리·취소 결과 확인 중에는 상세와 직접 스냅샷 URL에서 콘텐츠 접근을 막고, 반려 뒤에는 구매 권한에 따라 열람을 허용합니다. 접근 오류 발생 시 관련 캐시를 갱신합니다.
- 회원 환불 화면은 실제 GET과 POST `/purchases/{purchaseId}/refunds`를 사용합니다. 구매 목록·상세에서는 `refundInfo`로 신청 여부와 상태를 표시하고, 신청 화면에서는 서버 `refundable`·`refundDeadline`을 사용합니다. `refund: null`은 신청 이력이 없는 경우입니다. 중복 신청 방지, 409 `REFUND_BLOCKED`, 결과 상태와 반려 사유 표시, 신청 후 구매·환불 캐시 갱신을 지원합니다.
- `/admin/refunds`는 관리자 세션으로 목록·승인·반려 API를 실제 호출합니다. `processingStatus`로 처리 중과 결과 확인 중을 구분하고 그 상태에서는 승인·반려를 막습니다. 202의 토스트는 현재 진행 상태를 알립니다. 반려 사유를 검증하고, 처리 성공과 409 시 관리자 목록을 다시 확인합니다. 관리자 정산 조회와 보류·해제는 아래 정산 계약을 따릅니다.
- Mock은 서버 가격으로 `READY` 주문을 만들고 본인 목록만 반환합니다. confirm은 소유권·금액 확인 후 409 `PAYMENT_FAILED`로 끝나며 구매 권한을 만들지 않습니다. Mock 상세의 `canPurchase`는 false입니다. 회원·관리자 환불은 서버와 같은 168시간 경계, 신청 시각 기준 승인, 상태와 오류 계약을 사용합니다. 환불 진행 중인 구매는 열람·Mock 정산에서 제외하고 반려 후 기존 조건에 따라 복귀시킵니다. 저장 수수료를 유지하며 `mocks`와 `src`는 서로 import하지 않습니다(`mocks/independence.test.ts`).
- `http.ts`를 통한 쓰기 요청은 `XSRF-TOKEN` 쿠키 값을 `X-XSRF-TOKEN` 헤더로 보냅니다. 403 `INVALID_CSRF_TOKEN`이면 쿠키를 다시 읽어 한 번만 재시도합니다. 발급 주소로 보내는 관리자 사진 PUT은 별도 `fetch`로 전송합니다.
- **전환은 환경변수만 바꿉니다.** API 코드와 컴포넌트는 수정하지 않습니다. 기존 `USE_MOCK` 분기는 없앱니다.
- **mock과 프론트 코드는 서로 의존하지 않습니다.** mock은 백엔드를 대신하는 별도 서버라 백엔드와 다른 것은 내부 데이터뿐입니다. 그래서 백엔드처럼 `src`의 함수 · 타입 · 상수를 import하지 않고(타입 포함), `src`도 `mocks`를 import하지 않습니다.
  - mock에 필요한 검사 규칙 · 목록 · DTO 타입은 백엔드가 자기 코드로 갖듯 `mocks` 안에 둡니다(예: `mocks/lib/adminPlaceRules.ts`, `mocks/lib/reason.ts`, `mocks/fixtures/types.ts`). 화면의 입력 검사와 같은 규칙이어도 서버 쪽 검사로 따로 둡니다.
  - 서버가 만드는 응답 로직(예: 신고 대상 미리보기 `mocks/lib/reportTarget.ts`, 본문 비교 `reportContentComparison.ts`)은 `src`가 아니라 mock에 둡니다. 프론트는 응답을 그대로 보여 줍니다.
  - mock 테스트는 다른 mock 테스트처럼 HTTP로 직접 부르고, 프론트 API 함수 테스트는 `fetch`를 고정 응답으로 바꿔 확인합니다. 둘을 이어 붙이는 테스트는 두지 않습니다.
  - mock 컨테이너는 `frontend/mocks`만 연결해서 돕니다(`compose.override.yml`). mock이 `src`를 불러오면 `src`가 쓰는 패키지(예: `lucide-react`)가 없어 시작하지 못합니다(2026-12-02).
  - `mocks/independence.test.ts`가 양방향 import를, ESLint(`mocks/**`의 `no-restricted-imports`)가 mock → `src` import를 막습니다.

| 환경변수 | 용도 |
| --- | --- |
| `API_BASE_URL` | 브라우저의 `/api/*`를 전달할 기본 주소. 개발은 mock, 배포는 백엔드 |
| `BACKEND_URL` | 개발 전용. 정하면 `BACKEND_PATHS`의 경로만 이 백엔드로 보냄 |
| `API_INTERNAL_URL` | 서버 → 백엔드(또는 mock) 주소. 서버 전용 |
| `NEXT_PUBLIC_ADMIN_MEDIA_UPLOAD_ENDPOINT` | 실제 관리자 사진 PUT에 허용하는 저장소 S3 API 주소(Supabase: `https://프로젝트ID.storage.supabase.co/storage/v1/s3`, 백엔드 `STORAGE_ENDPOINT`와 같은 값). 빌드 시 공급. 기본 Mock에는 필요 없음 |
| `NEXT_PUBLIC_WS_URL` | 채팅 STOMP 주소. mock `ws://localhost:4000/api/v1/ws`, 백엔드 `ws://localhost:8080/api/v1/ws`. 비우면 같은 도메인의 `/api/v1/ws`(운영, 리버스 프록시). Next rewrites를 거치지 않음 (8.8) |
| `NEXT_PUBLIC_NAVER_MAP_CLIENT_ID` | 네이버 지도 Client ID (`ncpKeyId`, Web 서비스 URL·Dynamic Map 설정) |
| `NEXT_PUBLIC_NAVER_MAP_STYLE_ID` | (선택) Map Style Editor My Style ID. 설정 시 GL + 커스텀 스타일 |
| `NEXT_PUBLIC_NAVER_MAP_GL` | (선택) `true`면 Style ID 없이 GL 벡터맵만 사용 |
| `NEXT_PUBLIC_FIREBASE_API_KEY` · `_PROJECT_ID` · `_MESSAGING_SENDER_ID` · `_APP_ID` · `_VAPID_KEY` | 웹 푸시(FCM, 8.11). Firebase 웹 앱 설정값과 웹 푸시 인증서 공개 키. 비밀은 아니지만 문서 · 코드에 값을 적지 않음. 비우면 '이 기기에서 알림 받기'가 막히고 나머지는 그대로 |

**외부 API 키가 필요한 호출은 브라우저에서 직접 하지 않고** 백엔드를 거칩니다. 장소 검색(`GET /api/v1/places/search`)은 외부 지도 API가 아니라 백엔드가 우리 DB를 검색합니다(common 5.20, #366 · #430). 장소 상세와 같이 `BACKEND_URL` + `MEMBER_MAP_BACKEND=1`일 때만 백엔드로 가고(`src/proxy.ts`, 검색 결과를 눌러 여는 상세도 백엔드라야 하므로), 그 밖에는 mock이 응답합니다. 지도 탭 검색은 세션의 마지막 지도 중심을 약 100m 단위로 반올림해 `lat` · `lng`로 보냅니다(`entities/place/searchCenter.ts`). 주소로 위치 찾기(`GET /api/v1/addresses/search` · `/addresses/{id}/location`, common 5.31, #629)도 행정안전부 API를 백엔드가 부르며 `BACKEND_PATHS`에 있습니다. "주소로 찾기" 버튼은 좌표를 고르는 지도 화면 두 곳에 있습니다. 장소 직접 지정(`features/create-custom-place`의 `CustomPlaceFlow` 지도 단계)은 검색 패널을 여는 동안 지도를 내리고, 닫으면 찾은 위치 또는 마지막으로 맞춘 중심에서 다시 그립니다(지도는 처음 위치만 받음). 그래서 결과를 고르지 않고 닫아도 핀이 그대로이고, 보이는 핀과 '이 위치로 지정'의 좌표가 같습니다. 장소 직접 추가(`/places/new`, 자체 지도에서 고른 뒤 `CustomPlaceFlow` 입력 단계로 감)는 같은 `AddressSearchPanel`을 시트로 열어 지도를 그대로 두고, 고르면 `focus`로 옮깁니다. 이동이 끝나 `onCameraChange`가 새 중심을 넘길 때까지 확정 버튼을 막고, 이동이 끝나면 쓴 `focus`를 비웁니다(남기면 '좌표 다시 선택'으로 돌아와 지도를 새로 그릴 때 그 주소로 다시 옮겨 가 맞춘 핀을 잃음). 검색어를 바꾸거나 지운 직후에는 이전 결과를 고를 수 없습니다.

### 8.7 지도 SDK 경계

- 페이지와 feature는 `@/shared/map`의 `Map`, `MapMarker`, `MarkerCluster`와 자체 타입(`LatLng`, `Bounds`)만 사용합니다.
- `naver.maps.*`는 `shared/map/naver/` 밖에서 쓰지 않습니다 (lint로 강제).
- **지도 제공자 인터페이스(`MapProvider` 등)는 만들지 않습니다.** 구현이 하나뿐인 인터페이스는 형식적인 추상화입니다. 컴포넌트 props가 이미 경계 역할을 합니다.
- 제공자를 바꾸게 되면 `shared/map/kakao/` 같은 폴더를 추가하고 `Map.tsx`가 그것을 쓰도록 바꿉니다. 페이지는 수정하지 않습니다.
- 마커 안의 카테고리 핀 모양은 도메인 정보이므로 `entities/place/ui/PlacePin`이 담당하고, `MapMarker`의 children으로 넘깁니다.

### 8.8 실시간 연결 (STOMP)

메시지 형식은 [common_blueprint.md](common_blueprint.md) 5.9가 기준입니다. 1:1 DM에 적용했습니다(#192). 주소는 `NEXT_PUBLIC_WS_URL`(8.6), 없으면 같은 도메인의 `/api/v1/ws`입니다.

| 위치 | 하는 일 | 모르는 것 |
| --- | --- | --- |
| `shared/realtime/connection.ts` | STOMP 연결 하나(탭당). 쓰는 곳이 있으면(`acquire`) 연결하고 모두 놓으면 5초 뒤 끊음(화면 이동 중 유지). heartbeat 10초, 1초부터 두 배씩 최대 30초로 재연결, 다시 연결되면 구독 다시 맺기 · `onConnected` 알림. 끊긴 뒤 재연결 전에는 주입받은 확인 요청(probe)을 보내 401(재발급 실패) · 403(약관 재동의)이면 재연결을 멈춤 — 화면 이동은 QueryClient 공통 오류 처리가 함 (common 5.9) | 대화 · 메시지 같은 도메인 |
| `entities/conversation/api/realtime.ts` | `useConversationRealtime()`(여러 곳에서 불러도 구독은 하나): `/user/queue/dm` · `/user/queue/errors` 구독, 이벤트를 `setQueryData`로 `conversationKeys` 캐시에 반영, probe = `GET /conversations/unread-count`(`fetchQuery`), (재)연결 · 탭 복귀 시 목록 · 안 읽은 수 · 열어 둔 대화방(`?after=`, `nextCursor`가 null이 될 때까지)을 다시 맞춤. `sendMessage()`: 보내는 중 말풍선 → `/app/dm.send` → 확인 · 오류 · 10초 초과로 확정 · 실패 | 연결 관리 |
| `entities/notification/api/realtime.ts` | `useNotificationRealtime()`(종 아이콘 · 알림 화면, 구독은 하나): `/user/queue/notifications`의 `NOTIFICATION_CREATED`를 받으면 `notificationKeys` 전체를 다시 불러옴(소식에 내용이 없음). (재)연결 때 목록 · 안 읽은 수, 탭 복귀 때 안 읽은 수를 다시 불러옴. probe는 대화 실시간이 정하므로 정하지 않음 (common 5.16) | 연결 관리 |
| `entities/conversation/messageList.ts` | 메시지 합치기 순수 함수: 서버 id(숫자) 순 정렬, id 중복 제거, 확인이 오면 같은 `clientMessageId`의 보내는 중 말풍선 교체, 실패 · 다시 보내기 표시 (테스트 옆에) | React · 캐시 |

- `@stomp/stompjs`는 `shared/realtime/` 밖에서 import하지 않습니다 (지도 SDK와 같은 경계 규칙, 8.7).
- 컴포넌트는 지금처럼 `useMessages` · `useSendMessage` 같은 훅만 씁니다. 이벤트를 컴포넌트에서 직접 구독하지 않습니다.
- 보내는 중인 메시지는 `clientMessageId`로 캐시에 먼저 넣고, 같은 `clientMessageId`의 `MESSAGE_CREATED`를 받으면 확정합니다. 메시지 목록은 `id` 순으로 정렬하고 `id`로 중복을 없앱니다.
- 연결을 켜는 곳: 하단바(`BottomTabBar`, 탭 화면 전체), 대화방(`ChatScreen`), DM 보내기 시트(`SendDmSheet`, 하단바가 없는 화면에서도 열림), 홈 종 아이콘(`feed/_components/NotificationBell`) · 알림 화면. 대화 목록 · 안 읽은 수 · 메시지는 더 이상 폴링하지 않습니다.
- 메시지 캐시는 `MessageThread { items(오래된 순), olderCursor }`이고 `staleTime: Infinity`입니다(실시간으로 받은 메시지 · 보내는 중 말풍선을 덮어쓰지 않게). 이전 내역은 '이전 메시지 보기'로 앞에 붙입니다.
- 조회만으로는 읽음이 되지 않으므로, 대화방이 보이는 동안 상대가 보낸 마지막 메시지까지 `PATCH /read`를 보냅니다(`useMarkReadWhileVisible`).
- 실패한 메시지는 말풍선에 '다시 보내기'가 남고, 같은 `clientMessageId`로 다시 보냅니다(서버가 두 번 저장하지 않음). 사진은 아래 '사진 보내기', 장소 · 게시물 첨부는 백엔드가 아직 받지 않아 보내면 서버 오류 문구가 뜹니다.
- **그룹 채팅 (#202):** 1:1과 같은 `entities/conversation`을 씁니다(`type: DIRECT | GROUP`). DM 목록에 그룹도 최근 순으로 섞여 나오고, 대화방은 같은 `ChatScreen`에서 그룹이면 말풍선마다 보낸 사람 아이디 · 사진, 안내 메시지(만들기 · 초대 · 나가기 · 이름 변경, `systemText`)를 가운데에 보여 줍니다. 방장이 없어 이름 변경 · 초대는 멤버 누구나, 내보내기 UI는 없습니다. 초대할 사람은 새 메시지처럼 검색어가 없으면 팔로잉, 있으면 사람 검색(`useUserSearch`, #367) 결과에서 눌러 고르고 뺍니다(`messages/_components/UsernamePicker`, 그룹 만들기 · 초대 공용, #483). 나는 목록에서 빼고, 이미 참여 중인 사람은 '참여 중'으로 보여 주며 고를 수 없고, 인원이 다 차면 더 고를 수 없습니다. 인원(나 포함 3~10) · 이름(1~20자) 규칙 상수는 `@/entities/conversation`에 있습니다. `CONVERSATION_UPDATED`를 받으면 목록 · 상세를 다시 불러옵니다. **대표 사진(선택, common 5.15):** 그룹 만들기와 채팅방 설정에서 `messages/groups/_components/GroupImagePicker`로 고릅니다. 사진이 없으면 누르자마자 고르고, 있으면 '사진 바꾸기 · 사진 지우기' 창을 띄웁니다. 올리기는 `_lib/uploadGroupImage`(8.9 `prepareImage` → `uploadPhoto(file, "GROUP_IMAGE")`)이고, 만들기는 '만들기'를 누를 때 올려 `imageMediaId`로 함께 보냅니다(만들기가 실패해 다시 누르면 올린 사진을 다시 씀). 설정에서는 고르면 바로 올리고 `useChangeGroupImage`로 바꿉니다. `ConversationAvatar`는 `Conversation.imageUrl`이 있으면 그 사진, 없으면 참여자 얼굴을 보여 줍니다. 대화방에서 상대 말풍선 옆 사진을 누르면 그 회원의 프로필로 갑니다(1:1 · 그룹). **대화방 메뉴:** 대화방 오른쪽 위 ≡ 버튼(`messages/_components/ConversationMenu`)을 누르면 내 프로필 메뉴처럼 오른쪽에서 패널(`SideSheet`)이 열립니다. 1:1은 채팅방 알림(스위치) · 공유한 장소 · 공유한 이미지 · 채팅방 나가기(오른쪽 아래 고정), 그룹은 여기에 채팅방 편집(설정 화면으로) · 친구 초대하기가 더해집니다. 공유한 장소 · 이미지는 최근 6개를 3×2 네모(`messages/_components/SharedTiles`)로, 없으면 "아직 공유한 장소 · 이미지가 없어요"를 보여 주고, 제목의 `>`는 모아 보기 화면(`/messages/[id]/shared`, 탭은 URL)으로 갑니다. 데이터는 `useSharedAttachments`(`GET …/messages?attachment=`, 키는 상세 아래라 새 메시지가 오면 함께 다시 불러옴)입니다. 그룹 이름을 눌러 설정으로 가던 링크는 없앴습니다. 초대 폼(`InviteForm`)과 나가기 확인 창(`LeaveConversationSheet`, 1:1은 "지금까지의 대화는 다시 볼 수 없어요")은 패널을 닫고 아래에서 올라오며, 대화방과 채팅방 설정이 함께 씁니다.
- **읽음 표시 (#217):** 메시지마다 안 읽은 사람 수를 말풍선 옆에 숫자로(0이면 숨김). 계산은 순수 함수 `entities/conversation/readReceipts.ts`(`unreadBy` · `advanceRead`)이고, `READ_UPDATED`와 새 메시지(보낸 사람은 자기 메시지까지 읽음)로 상세 캐시의 `readPositions`를 바로 옮깁니다.
- **차단 (#179 프로필 · #256 채팅, common 5.14):** 차단 · 해제는 프로필과 대화방 두 곳에서 써서 `features/block-user`에 둡니다. `useBlockUser(username)`가 `mutate(true | false)`로 차단 · 해제를 부르고(요청은 차단 목록 화면과 같은 `requestBlockChange`, #179의 방식 그대로: 프로필 캐시를 먼저 바꾸고(`blockState.withBlocked`) 실패하면 되돌림, 이미 원하는 상태(409 `ALREADY_BLOCKED` · 404 `BLOCK_NOT_FOUND`)는 성공으로 봄(`isAlreadyBlockState`), 끝나면 모든 캐시를 다시 불러옴), 결과는 알림으로 보여 줍니다. 차단 · 해제 모두 바로 부르지 않고 확인 창을 거칩니다: `BlockUserSheet`("정말 차단하시겠습니까?" + 차단하면 생기는 일), `UnblockUserSheet`("차단을 해제하시겠습니까?" + 해제하면 생기는 일). 안내 문구는 서버 규칙(common 5.14)과 맞춰 두므로 규칙이 바뀌면 함께 고칩니다. 프로필: 오른쪽 위 ⋯ 메뉴(`_components/BlockUser.tsx`의 `BlockMenu`, 프로필에서만 써서 라우트 안에 둠)에 '차단하기'(차단한 회원이면 '차단 해제'). 내가 차단한 회원(`User.isBlocked`)은 팔로우 · 메시지 대신 `UnblockButton`, 탭 대신 "차단한 계정이에요" 안내를 보여 주고 게시물 · 컬렉션을 요청하지 않으며, 팔로워 · 팔로잉 숫자는 목록으로 이동하지 않습니다. 대화방: 내가 차단한 상대와의 1:1(`Conversation.blockedByMe`)은 내역은 그대로 보이고, 입력창 대신 "차단한 회원이에요" 안내와 `UnblockButton`을 보여 줍니다. 상대가 나를 차단한 경우는 알리지 않으므로 입력창이 그대로이고, 보낸 메시지도 평소처럼 보내지고 '안 읽음'으로 남습니다(서버가 상대에게 숨겨 전달하지 않음). 1:1 열기 · 그룹 만들기 · 초대의 409 · 404도 서버 문구를 그대로 보여 줍니다(프로필의 '메시지' 버튼 포함). 차단 중에 주고받은 메시지(1:1 · 그룹, 차단을 풀어도 계속 숨김)와 나를 차단한 회원의 프로필(404)은 서버가 걸러 주므로 화면 처리는 없습니다. mock은 숨긴 메시지와 프로필 404를 흉내 내지 않습니다.
- **사진 보내기 (#230, common 5.10):** 메시지 하나에 사진 1장, 글은 함께 보낼 수 있습니다.
  - 순서: 고른 사진을 `prepareImage`(8.9와 같은 압축 · EXIF 제거)로 준비 → 보내는 중 말풍선(브라우저 임시 주소로 미리보기) → 화면이 넘긴 업로드 함수(`uploadPhoto(file, "MESSAGE")`: 발급 · 저장소 PUT · 확인) → `/app/dm.send`에 `attachment: { type: "IMAGE", mediaId }`. 업로드 실패도 말풍선을 '실패'로 바꾸고, 다시 보낼 때 이미 올린 사진이면 `mediaId`를 그대로 씁니다(같은 `clientMessageId`).
  - 제한 시간: 사진 준비 · 업로드는 60초(`UPLOAD_TIMEOUT`), 서버 확인은 보낸 뒤부터 10초입니다. 업로드가 응답 없이 멈춰도 '다시 보내기'로 넘어갑니다.
  - 조합: 업로드 함수는 대화방 화면이 `useSendMessage(id, uploadImage)`로 넘깁니다. `entities/conversation`은 `entities/media`의 API 함수를 부르지 않습니다(5장 ※2).
  - 개발 연결: 피드 연동(#227)으로 `/api/v1/media/:path*`가 `BACKEND_PATHS`에 들어가, `BACKEND_URL` 모드에서는 채팅 사진도 실제 백엔드로 올립니다. 백엔드에 채팅 버킷(`dm-images`) 설정이 없으면 채팅 사진 업로드만 503입니다. mock만으로는 끝까지 동작합니다.
  - 표시: 서버가 주는 `attachment.url`은 우리 API 주소(`/api/v1/…/image`, 302로 서명된 주소)라 **Next 이미지 최적화를 끕니다**(`Photo`가 `/api/` 주소는 `unoptimized`). 최적화 서버는 쿠키 없이 가져와 401이 납니다. 확정된 말풍선은 임시 주소를 해제하고 서버 주소로 바꿉니다.
- **장소 보내기 (#236, common 5.12):** + 버튼의 장소 고르기(검색 · 저장한 장소)에서 고른 장소를 `attachment: { type: "PLACE", placeId }`로 보냅니다. 업로드가 없어 바로 보내고, 글과 함께 보낼 수 있습니다. 카드는 서버가 주는 지금 장소 정보이고, `place: null`이면 "찾을 수 없는 장소"입니다.
  - 개발 연결: 장소 고르기 화면의 **저장한 장소**(`GET /saved-places`)는 `BACKEND_PATHS`에 있어(#301) `BACKEND_URL` 모드에서 실제 백엔드로 가고, 저장한 장소로는 끝까지 동작합니다. **장소 검색**(`GET /places/search`)은 `MEMBER_MAP_BACKEND=1`이면 백엔드(#430)라 끝까지 동작하고, 아니면 mock id(`p-momo` 등)를 고르게 되어 실제 백엔드가 400 `INVALID_INPUT`으로 거절합니다. mock만으로는 끝까지 동작합니다.
- **링크 가져오기 (#333, common 5.18):** `/import`의 `_api`가 `POST · GET · DELETE /place-imports`를 부르고, `BACKEND_URL`을 정하면 `BACKEND_PATHS`로 백엔드에 갑니다. 진행 화면은 `job.step`을 **지금 진행 중인 단계(1부터, 시작 전 0)** 로 읽습니다(`_lib/importJob.ts`의 `stepState` · `progressPercent`). 확인이 필요한 후보는 `matchedPlace`가 null이고 비슷한 장소가 `alternatives`에 와서, 위치 바로잡기는 그 목록에서 고르거나 검색 · 직접 지정합니다. 실패하면 `afterFailure`가 링크를 읽지 못한 실패(`SOURCE_*` · `CONTENT_EMPTY`)는 텍스트 붙여넣기로, 분석 실패는 링크 입력으로 돌려보내고 서버 `failureReason`을 그대로 보여 줍니다. 저장 출처는 `saveSource`가 링크면 원문 URL(`refId`), 텍스트면 null로 보냅니다. 우리 DB에 없는 후보에 `geocodedLocation`(행정안전부 API로 주소를 바꾼 건물 기준 위치)이 오면, 위치 바로잡기가 그 위치를 지도에 보여 주고 '이 위치로 내 장소 등록하기'로 `CustomPlaceFlow`의 기존 `location` 속성(입력 단계로 바로, '좌표 다시 선택'은 그 위치에서 지도)을 써서 등록합니다. 지도 코드(`shared/map`, `CustomPlaceFlow`)는 바꾸지 않습니다. 백엔드 DB에 상가 정보가 아직 없어 지금은 대부분 확인 필요로 나옵니다.
- **게시물 공유 (#241, common 5.13):** 게시물 카드의 공유 버튼 → 'DM으로 보내기' · '다른 앱으로 공유'(기기 공유 · 링크 복사) 시트. DM은 받는 사람 고르기 시트(`features/send-dm`의 `SendDmSheet`)에 `share`(첨부 · 보내는 중 카드 · 한 줄 요약)를 넘겨 `attachment: { type: "POST", postId }`로 보냅니다(업로드 없음).
  - 카드: 위에 작성자(사진 · 아이디, 누르면 프로필), 아래에 게시물(첫 사진 · 첫 줄) 또는 "볼 수 없는 게시물이에요". 서버가 보는 사람마다 `post`를 null로 주므로 프론트는 권한을 계산하지 않습니다.
- **mock 결정 (2026-11-28):** mock 서버에 의존성 없는 최소 WebSocket · STOMP(`mocks/realtime.ts`, `ws://localhost:4000/api/v1/ws`)를 넣어 mock과 백엔드가 같은 코드로 동작합니다. `USE_MOCK` 같은 분기는 없고 주소(`NEXT_PUBLIC_WS_URL`)만 바꿉니다(8.6). mock의 보내기 규칙 · 오류 코드 · 중복 처리도 백엔드와 같습니다.

---


### 8.9 사진 업로드 (게시물 작성)

게시물 작성(`/posts/new`)은 고른 사진을 먼저 올리고, 게시물에는 사진 id만 보냅니다(백엔드 media 모듈, #170).

```
[게시] → 사진마다 (순서대로)
           ① 1:1로 자른 사진 (사진 선택에서 기기 사진을 자름)
           ② canvas로 다시 그리기: EXIF(촬영 위치 GPS · 기기 정보) 제거, 회전 적용, 압축(아래)
           ③ POST /media/presigned { contentType, sizeBytes } → { mediaId, uploadUrl, uploadHeaders }
           ④ PUT uploadUrl (저장소에 직접, uploadHeaders 그대로. Content-Length는 브라우저가 채움)
           ⑤ POST /media/{mediaId}/confirm
       → POST /feeds { content, visibility, splitContent, items }
```

- 압축: 긴 변 1440px(피드 최대 폭 480px × 고해상도 3배), WebP 0.8. 브라우저가 WebP를 못 만들면(일부 Safari는 PNG를 돌려줌) JPEG 0.82. 1MB를 넘으면 품질을 0.7 → 0.6으로 낮추고, 그래도 넘으면 긴 변을 0.8배씩 줄여 다시 시도합니다(최대 3번). 끝까지 10MB(서버 제한)를 넘으면 올리지 않습니다. 재시도 순서는 `encodeWithinTarget`(저장 함수를 받는 순수 로직)로 테스트합니다.
- 위치: 채팅 사진(#230)이 두 번째 사용처라 승격했습니다(6장). 발급 · 저장소 PUT · 확인은 `entities/media`(`uploadPhoto(file, purpose)`, 용도 `FEED` · `MESSAGE` · `GROUP_IMAGE` · `SAVED_PLACE`(저장 장소 사진, #301) · `PROFILE_IMAGE`(프로필 사진, #459)), 다시 그리기 · 압축은 도메인이 없는 `shared/lib/image.ts`(크기 계산은 순수 함수)입니다. 여러 장을 순서대로 올리는 `_lib/uploadPhotos.ts`는 게시물 작성에만 있어 페이지 범위에 남깁니다.
- 보여 주기(#231): 게시물 사진 주소는 백엔드가 만든 1시간 서명 주소(비공개 버킷 `feed-images`, 30분 단위로 같은 주소)입니다. `Photo`는 최적화를 건너뛰어 `next/image`의 호스트 검사를 거치지 않으므로 `next.config.ts`의 `remotePatterns`에는 넣지 않습니다(넣으면 최적화 서버가 아무 저장소의 서명 주소든 받아 변환함, #276 리뷰). 최적화를 건너뛰는 기준은 `shared/lib/imageSource.ts`의 `skipsImageOptimization`입니다(기기 사진 · 권한 확인 API(`/api/…`, 채팅 사진 · 게시물 대표 사진) · S3 서명 쿼리 `X-Amz-Signature`가 붙은 저장소 서명 주소). 저장소 종류(Supabase → AWS S3)가 바뀌어도 서명 방식이 같아서 호스트 대신 서명 쿼리로 판단합니다.
- 채팅의 게시물 카드 사진은 바뀌지 않는 대표 사진 주소(`/api/v1/feeds/{id}/cover`, 302 → 서명 주소, common 5.13)라 대화방을 오래 열어 둬도 만료되지 않습니다. `next.config.ts`의 `BACKEND_PATHS`에 이 경로가 있습니다. 업로드 때 이미 줄여서 다시 줄일 필요가 없고, 주소가 바뀔 때마다 Next 서버가 다시 처리하지 않게 하려는 것입니다. 피드는 `staleTime` 30초라 화면에 다시 들어오면 새 주소를 받습니다.
- 저장소 PUT은 우리 API가 아니라서 `http`(쿠키 · CSRF)를 쓰지 않고 `fetch`로 보냅니다(`_api` 안에서만).
- 진행 상태는 "사진 올리는 중 n/전체"로 보여 줍니다. 일부만 실패하면 성공한 사진의 `mediaId`를 기억해 두고, 다시 누르면 남은 사진만 올립니다(업로드 주소는 한 번만 쓸 수 있음).
- 브라우저가 읽지 못하는 형식(예: Chrome의 HEIC)은 올리기 전에 안내합니다. HEIC 변환은 후속입니다.
- **사진 위치 맞추기 · 1:1 자르기:** 게시물 · 프로필 · 그룹 대표 사진은 **올리기 전에 정사각형으로 잘라** 저장합니다(원본은 올리지 않음, 백엔드 · API 변경 없음). 틀 안에서 사진을 끌어 보일 위치를 고르고, 두 손가락 · 휠 · 키보드(화살표, +/-)로 최대 4배까지 확대합니다. 계산은 `shared/lib/crop.ts`(순수 함수, 영역은 사진 폭 · 높이 대비 비율로 들고 있음), 틀은 `shared/ui/ImageCropper`, 자르기는 `shared/lib/image.ts`의 `cropImage`(회전 적용 → 고른 영역만 긴 변 1440px 이하 JPEG 0.92)이고, 자른 파일은 위의 `prepareImage` → 업로드를 그대로 거칩니다.
  - 게시물: 사진 선택 화면의 위쪽 미리보기가 정사각형 틀입니다. 사진마다 위치를 맞추고 [다음]을 누르면 `_lib/draft.ts`의 `applyCrops`가 한 장씩 잘라 `DraftPhoto.url · file`을 자른 사진으로 바꾸고 원본 · 위치는 `source`에 남깁니다(사진 선택으로 돌아오면 원본으로 다시 맞춤, 같은 위치면 다시 자르지 않음). 위치를 바꾼 사진은 앞서 올린 기록을 지워 새로 올립니다. 수정의 원래 사진(이미 올린 사진)은 원본이 없어 위치를 바꿀 수 없습니다.
  - 게시물 사진 칸은 피드 카드 · 사진 선택 · 게시 완료 · 프로필 격자 모두 1:1입니다(예전 13:10). 예전에 올린 사진은 원래 비율 그대로라 가운데 기준으로 잘려 보입니다.
  - 프로필 · 그룹 대표 사진: `ProfileImagePicker` · `GroupImagePicker`가 사진을 고르면 `shared/ui/ImageCropSheet`(원형 안내, 자르는 영역은 정사각형)를 띄우고, [완료]를 누르면 자른 파일을 `onPick`으로 넘깁니다. 부르는 쪽(프로필 편집 · 온보딩 · 그룹 만들기 · 채팅방 설정)은 바뀌지 않았습니다.
- 게시물 항목(#308): 게시물은 **사진 · 텍스트 항목을 순서대로** 나열하고, 장소는 항목마다 0~1개 붙이는 속성입니다(장소로 묶지 않음). 작성 화면은 사진 선택 → 항목 정리와 본문 · 공개 범위(한 화면, #650) 순서입니다.
  - 요청 `items[]`: 사진 `{ type: "PHOTO", mediaFileId, placeId, caption }`, 텍스트 `{ type: "NOTE", placeId, text }`. 사진 10장 · 텍스트 10개는 따로 셉니다
  - 화면 이름과 API 이름: 본문 = `content`, 한마디(사진마다 쓰는 글) = `caption`, 텍스트(사진 자리에 글이 보이는 항목) = `NOTE`, [사진마다 한마디 쓰기] = `splitContent`
  - 본문 규칙: [사진마다 한마디 쓰기]를 끄면 본문 필수 · 한마디는 보내지 않음(`null`), 켜면 본문 · 한마디 선택이지만 본문 · 한마디 · 텍스트 중 글이 하나는 있어야 합니다. 텍스트 글은 항상 필수, 한마디 · 텍스트는 500자
  - [이전 장소] 드롭다운은 **작성 중인 이 게시물**의 다른 항목에 붙인 장소만 보여 줍니다(메모리에서만 만들고 저장하지 않음, 예전 게시물 장소는 넣지 않음). [이전 한마디 가져오기]는 앞 사진 한마디를 글자만 복사합니다(원본과 연결하지 않음). 판단은 `_lib/draft.ts`의 순수 함수(`sessionPlaces` · `previousCaption` · `publishError` · `toItemInputs`)로 테스트합니다
  - [장소 없는 사진에 같은 장소 붙이기](#651) 체크박스: 장소 시트를 열어 고른 장소를 **장소가 없는 사진에만** 붙입니다(이미 장소가 있는 사진은 덮어쓰지 않고, 텍스트는 대상이 아님). 한 번 적용하면 체크는 꺼지고, 이후 추가한 사진에는 자동으로 붙이지 않으며 다시 켜서 고르면 다시 적용합니다. 장소 없는 사진이 없으면 비활성입니다. 계산은 `_lib/draft.ts`의 순수 함수(`photosWithoutPlace` · `applyPlaceToEmptyPhotos`)로 테스트합니다
  - 장소 고르기 시트(#604, `posts/_components/PlacePickerSheet.tsx`)는 검색창 아래 ‘내가 찜콩한 장소’(처음 탭, 찜콩한 곳이 없어도) · ‘전체 검색’ 탭을 오가고, 아래에 ‘지도에서 직접 지정’이 늘 보입니다. 찜콩 탭은 지도 탭과 같은 컬렉션 칩(`entities/collection`의 `CollectionChips`, ‘컬렉션 없음’ 칩은 숨김. 칩 줄 끝 버튼으로 시트 안에서 여러 줄로 펼치고, 칩을 고르면 접음: `PickerCollectionChips`)과 검색어로 저장 목록을 거르고(`_lib/placePicker.ts`, + 테스트), 검색어 없이 전체를 볼 때만 위에 최근 사용한 장소(이 게시물의 다른 항목 · 일정 방문 기록)를 보여 주고 아래 목록에서는 뺍니다. 찜콩한 장소는 SYSTEM 장소이거나 내 장소라 게시물 저장(`PlaceLinkUseCase.resolveLinkable`)이 받으므로 백엔드 변경은 없습니다
  - 컬렉션 칩 줄(`CollectionChips`, 지도 탭 · 장소 고르기 공통)은 한 줄일 때 마우스로 끌어서 옆으로 움직이고 놓으면 관성으로 미끄러집니다(#605, `entities/collection/ui/useDragScroll.ts`). 스크롤바를 숨겨 일반 마우스로는 옆으로 갈 방법이 없어서입니다. 마우스만 처리하고(터치 · 트랙패드는 기본 스크롤), 5px 넘게 끌었을 때만 놓은 직후 클릭을 무시하며, 동작 줄이기 설정이면 관성 없이 끌기만 합니다. 속도 · 마찰 계산은 `dragScroll.ts`(+ 테스트)
  - 응답의 `content`는 본문을 비우면 `null`이라 변환에서 빈 문자열로 받고, 목록 한 줄 미리보기는 `previewText`(본문 → 없으면 첫 한마디 · 텍스트)를 씁니다
  - 보여 주기(#324): 피드 카드는 `Post.items` 순서로 넘겨 봅니다. 텍스트는 사진 자리에 메모지 모양 글 카드, 사진의 한마디는 장소 바 아래, 장소 바는 지금 장면의 장소(`placeOfItem`)입니다. 항목이 없으면 넘기는 영역을, 본문이 없으면 본문 줄을 숨깁니다
  - 썸네일(그리드 · 검색 · 장소 게시물 줄 · 게시 완료)은 `PostThumb`(첫 사진, 사진이 없으면 첫 텍스트)으로만 그립니다. `photos[0]`을 바로 읽으면 텍스트만 있는 게시물에서 깨집니다
  - 수정 · 삭제(#327): 피드 카드 ⋯ 메뉴는 작성자 공개 id와 내 공개 id를 비교해 내 글이면 수정 · 삭제, 남의 글이면 작성자 차단(신고는 #322 화면). 수정은 작성 화면(`posts/_components`, 작성 · 수정 공통이라 부모 폴더)을 `fromPost`로 원래 내용으로 채워 다시 쓰고, 원래 사진은 응답의 `mediaFileId`(작성자 본인에게만 옴)로 다시 올리지 않고 보냄. 삭제는 확인 시트(`features/delete-post`) 뒤 목록 캐시에서 빼고(`withoutPost`), 이미 지워진 글(404)도 목록에서 뺌
  - 게시 전 미리보기: 작성 중인 내용을 `toPreviewPost`로 피드 게시물 모양으로 바꿔 `PostCard preview`로 보여 줍니다. 아직 없는 게시물이라 넘겨 보기만 되고 나머지(프로필 · 장소 바 · 좋아요 · 댓글 · 공유 · 저장)는 `inert`로 막습니다
- mock: `mocks/handlers/media.ts`가 같은 계약 · 오류 코드로 발급 · 확인하고, 저장소는 같은 출처의 `/api/v1/mock-storage/{key}`입니다(`USE_MOCK` 분기 없음).
- 표시: 개발·운영 모두 `MEDIA_PUBLIC_HOST`에 공개 버킷 호스트(Supabase: `프로젝트ID.supabase.co`, 공개 사진 경로 `/storage/v1/object/public/**`만 허용)를 지정해 `next/image` 허용 목록에 추가합니다(관리자 장소 사진). Supabase는 CORS를 모든 출처에 열어 두어 따로 설정하지 않습니다.
- 크기: 저장소 버킷 최대 크기는 1MB(1,048,576바이트, Supabase 버킷 설정, 넘으면 PUT 413)로 압축 목표(`TARGET_BYTES`)와 같습니다. 버킷 크기를 바꾸면 압축 목표도 같이 맞춥니다.

**장소 직접 추가 · 내 장소 만들기 (#312, common '내 장소 만들기'):**
- `/places/new`: 위에서 검색해 저장하거나, 지도를 움직여 가운데 핀 위치에 **내 장소를 만듭니다**("이 위치에 내 장소 만들기" → `CustomPlaceFlow` → `POST /places`). 만든 장소는 바로 내 지도에 저장되고, 사진 추가 단계(`SavedPlacePhotoStep`, 건너뛰기 가능)를 거쳐 내 지도로 이동합니다. 사진 단계 시트를 닫아도 건너뛰기와 같이 내 지도로 갑니다(입력 화면에 남으면 같은 장소를 다시 만들 수 있어서). 주변 장소 묶음은 화면 줌을 함께 보내 같은 줌에서는 지도를 옮겨도 칸 크기가 같습니다(common 회원 공개 상세의 `zoom`).
- 내 장소는 항상 비공개라 입력 · 수정 화면에 공개 범위 선택이 없고(`UpdatePlaceInput`에도 없음), 사진 칸도 없습니다(사진은 만든 뒤 저장 장소 사진). 게시물에 올리면 그 게시물의 공개 범위를 따라 다른 회원에게 보입니다(common '내 장소 만들기'). 공개 지도 제보는 내 지도에서 그 장소를 눌러 뜨는 카드에서 시작합니다(#311, #517).
- `CustomPlaceFlow`는 게시물 작성의 장소 연결(`LinkStep`)과 링크 가져오기의 위치 바로잡기(`FixLocationStep`)도 써서, 거기서 만든 장소도 내 지도에 저장됩니다. `useCreateCustomPlace`는 성공하면 저장 목록을 다시 받습니다.
- mock `POST /places`도 항상 비공개 · 내 지도 저장 · 백엔드와 같은 오류 코드입니다(`mocks/handlers/myPlace.test.ts`).

**내 지도에서 장소 제보 (#311 · #517, common '회원 장소 제보'):**
- 내 지도 → 저장 장소 핀 선택 → 장소 카드의 "나만 보는 장소예요 · 공개 지도에 제보하기" → `/places/[placeId]/submit`. 이 줄은 서버의 `canSubmitPlace === true`와 장소 공개 UUID가 모두 있을 때만 보이고, 카드를 펼치지 않아도 제목 아래에 보입니다(`SubmitPlaceHint`). 공개 지도 장소 · 이미 제보한 장소에는 보이지 않습니다.
- 이미 제보한 장소는 같은 자리에 저장 목록의 `submissionStatus`(#519)로 상태를 보여 줍니다. `PENDING`은 "제보 검토 중이에요", `APPROVED`는 "공개 지도에 등록된 장소예요"(둘 다 링크 없음), 가장 최근 제보가 `REJECTED`이고 `canSubmitPlace`이면 "제보가 반려됐어요 · 다시 제보하기" 링크와 그 아래 반려 사유(`submissionRejectReason`, 두 줄까지)입니다. 다시 제보하는 화면 위에는 전체 반려 사유를 경고 안내로 보여 줍니다. 고르는 규칙은 `(main)/_lib/submissionHint.ts`(순수 함수 · 테스트)에 있습니다. 접수에 성공하면 목록을 다시 받기 전에도 캐시의 그 장소를 `PENDING`으로 바꿉니다. 제보 화면에 직접 들어왔는데 이미 제보한 장소면 빈 화면 제목으로 그 상태를 알립니다.
- 장소 상세(#524)에도 저장한 장소면 컬렉션 문구 아래에 같은 안내 줄을 보여 줍니다(상세 응답 `saved`의 같은 필드). 상세에서 들어간 제보는 `/places/[placeId]/submit?from=place`이고, 뒤로가기와 제보 완료 뒤 상세로 돌아갑니다(완료 토스트는 바로 띄움). 접수에 성공하면 상세 캐시의 저장 기록도 `PENDING`으로 바꿉니다. 지도 카드 · 상세 두 곳이 써서 `SubmitPlaceHint`는 `(main)/_components`에 둡니다.
- 목록 보기의 선택 관리에는 제보 버튼이 없습니다(컬렉션 → 방문 완료/방문 취소 → 사진 → 삭제 4칸). 한 곳만 대상으로 하는 동작이라 지도 카드로 옮겼습니다(#517).
- 라우트는 저장 항목 id 대신 원본 장소 공개 UUID를 씁니다. 직접 접근 · 새로고침에서도 `GET /saved-places`를 다시 조회해 본인의 제보 가능 장소만 엽니다. 이름 · 카테고리 · 설명은 편집하고 주소 · 좌표는 읽기 전용으로 보여 줍니다. 개인 메모 · 사진은 표시하지 않습니다.
- 제출 중에는 입력과 버튼을 잠그고 연속 제출을 막습니다. 일반 네트워크 실패는 입력을 보존해 다시 시도할 수 있습니다. 중복(409)은 이미 제보한 상태를 안내하고 목록 자격을 갱신합니다. 성공 시 저장 목록에서 해당 장소의 제보 자격을 끄고 재조회를 요청하고 `/map`으로 돌아가 `pickong:place-reported`를 소비해 한 번만 토스트를 띄웁니다.
- 기존 관리자 제보 화면을 사용합니다. Mock에서도 저장 목록의 자격을 계산하고, UUID 기반 접수를 201로 반환하며, 중복 제한 · 반려 후 재제보 · 별도 SYSTEM/PUBLIC 장소 생성을 적용합니다. `mocks`와 `src`는 서로 import하지 않습니다.

| 실행 모드 | 저장 목록 · 회원 제보 · 관리자 제보 | 공개 지도 |
| --- | --- | --- |
| Mock 전용 (`API_BASE_URL` 기본값, `BACKEND_URL` 미설정) | 동일 Mock 서버 | Mock |
| 혼합 (`BACKEND_URL`, 기본 Mock `API_BASE_URL`) | 동일 Spring Boot 서버 | Mock |
| 혼합 + `MEMBER_MAP_BACKEND=1` | 동일 Spring Boot 서버 | Spring Boot |
| 실제 백엔드 (`API_BASE_URL`을 Spring Boot로 설정) | 동일 Spring Boot 서버 | Spring Boot |

혼합 모드의 공개 지도가 Mock이면 실제 백엔드에서 승인한 장소는 그 지도에 나타나지 않습니다.

**남의 내 장소 가져오기 (#509, common '남의 내 장소 가져오기'):**
- 게시물에 올라온 남의 내 장소를 저장하면 서버가 내 복제본을 저장하므로, 저장 목록의 `place.id`는 원래 게시물의 장소 id와 다릅니다. "저장됨" 판단은 장소 id를 직접 비교하지 않고 `entities/place`의 `findSavedPlace` · `savedPlacesByPlaceId`(순수 함수, `savedLookup.ts`)로 `place.id` 또는 `copiedFromPlaceId`가 같은 저장 기록을 찾습니다(`SavePlaceButton` · `PlaceSaveToggle` · `SavePlaceSheet`). 지도 · 검색처럼 공개 장소나 내 장소만 다루는 곳은 장소 id 비교 그대로입니다.

**찜콩 → 컬렉션 담기 (#548):**
- 찜콩은 내 지도에 바로 저장하고(`POST /saved-places`, `collectionIds: []`), 이어서 "컬렉션에도 담을까요?" 단계를 보여 줍니다. 고르고 [컬렉션에 담기]를 누르면 컬렉션마다 `POST /collections/{id}/items`를 부르고, [건너뛰기]면 내 지도에만 남습니다. 저장 API는 컬렉션을 받지 않습니다(값이 있으면 400 `COLLECTION_LINK_NOT_SUPPORTED`).
- 담기는 `features/save-place`의 `useAddToCollections` 하나로 합니다. 저장 목록을 새로 받아 원래 장소 id를 내 복제본 id로 바꿉니다(`collectionPlaceIds`, 순수 함수 + 테스트). 컬렉션 API는 내가 저장한 장소 id만 받기 때문입니다(#509).
- 쓰는 곳: `SavePlaceSheet`(게시물 · 검색 · 피드 지도 · 컬렉션 상세 · 방문 지도 · 장소 직접 추가. 장소 하나면 시트를 열 때 바로 저장), `PlaceSaveToggle`(지도 카드 · 장소 상세, 저장 뒤 `CollectionAddSheet`), 장소 상세의 "컬렉션에 담기"(이미 찜콩한 장소), AI 링크 가져오기의 컬렉션 단계, 내 지도 "선택 관리 → 컬렉션"(담기만. 컬렉션에서 빼는 API가 없어 "이동"은 두지 않음).
- 지도 탭은 찜콩한 장소를 공개 핀에서 빼고 내 찜콩 핀으로 그리므로, 저장하면 선택한 공개 장소 카드가 사라집니다. 그래서 `MyMapView`가 찜콩 시트 · 컬렉션 담기 시트를 카드 밖에서 직접 열고(`PlaceSaveToggle`의 `onSaved`, `SavePlaceButton`의 `onOpen`), 선택을 내 찜콩 장소로 옮겨 카드를 유지합니다(판단은 `map/_lib/mapSelection.ts`의 `selectionAfterSave`, + 테스트).
- AI 링크 가져오기는 저장 → 담기 순서를 `import/_lib/importJob.ts`의 `saveThenAddToCollections`(+ 테스트)로 합니다. 담기만 실패해 다시 누르면 같은 장소일 때 저장 API를 다시 부르지 않고 앞의 저장 결과(`reusableSaveResult`)를 씁니다.
- 테스트 (#564): 시트 단계 이동 · 담기 요청 · 건너뛰기 · 일부 실패 후 재시도 · 복제본 id는 `features/save-place/saveToCollectionFlow.test.tsx`에서 확인합니다. `fetch`만 가짜 서버로 바꾸고 시트 · 훅 · API 클라이언트는 실제 코드를 씁니다. 클릭이 필요한 컴포넌트 테스트는 파일 맨 위에 `// @vitest-environment happy-dom`을 적고 `@testing-library/react`로 그립니다. 기본 환경은 `node`입니다.

**저장 장소 사진 (#301, 백엔드 #292 · #293, common '저장 장소 사진'):**
- 저장한 장소마다 내 사진 1장(장소당 1장, 여러 장 한꺼번에 올리기는 보류). SYSTEM 장소처럼 기본 사진(`place.imageUrl`)이 있어도 내 사진을 따로 둡니다. 화면은 `displayPhoto`(`entities/place/savedPhoto.ts`, 순수 함수)로 **내 사진 → 기본 사진** 순서로 고르고, 사진 자리를 쓰는 컴포넌트에는 `placeWithDisplayPhoto`로 사진만 바꾼 장소를 넘깁니다(내 지도 핀 카드 · 저장 목록 · 장소 상세 맨 위 사진).
- 데이터: 저장 장소 응답의 `photo: { id, url, createdAt } | null`(`SavedPlace.photo`). 별도 목록 API는 없고, `url`은 서명 주소라 저장 장소 목록을 다시 받을 때마다 새로 씁니다.
- 위치: 업로드 · 교체 · 삭제와 편집 UI는 `features/saved-place-photo`(`SavedPlacePhotoEditor`, 저장 직후 단계 `SavedPlacePhotoStep`). 사용처가 내 지도 선택 관리(`map/_components/SavedListView`)와 장소 직접 추가(`places/new`) 두 곳이라 feature에 둡니다. API 호출은 `entities/place`의 `savedPlaceApi.addPhoto / replacePhoto / removePhoto`입니다.
- **프로필 사진 (#459, common 5.23):** `features/change-profile-image`. 사용처가 프로필 편집과 온보딩 두 곳이라 feature에 둡니다. `ProfileImagePicker`(사진이 없으면 바로 앨범, 있으면 '앨범에서 고르기 · 기본 이미지로' 창), `useChangeProfileImage`(8.9 `prepareImage` → `uploadPhoto(file, "PROFILE_IMAGE")` → `PUT /me/profile-image`, 순서는 순수 함수 `changeProfileImage`와 테스트), `useRemoveProfileImage`. 프로필 편집은 고르는 즉시 바꾸고('프로필 저장'과 따로), 온보딩은 가입 전이라 미리보기만 하다가 가입 완료 직후 올립니다(실패해도 가입은 유지, 안내 토스트).
- 사진 바꾸기: 압축 · 업로드(presigned → PUT → confirm)를 먼저 하고, 사진이 있으면 **바꾸기 API(`PUT /saved-places/{id}/photos/{photoId}`) 한 번**, 없으면 등록입니다. 서버가 한 트랜잭션에서 바꾸므로 어느 단계가 실패해도 기존 사진은 남습니다(삭제 → 등록으로 나누면 등록 실패 때 기존 사진이 사라짐, #310 리뷰). 순서는 `changeSavedPlacePhoto`(API를 넘겨받는 순수 로직)로 테스트합니다. 성공 · 실패 모두 저장 목록과 장소 상세를 다시 받습니다.
- 입구: ① 내 지도 > 목록 > **선택 관리**에서 한 곳만 골랐을 때 **사진** 버튼(여러 곳을 고르면 비활성) ② 장소 직접 추가(`/places/new`)에서 검색으로 고른 장소를 저장하거나 지도로 지정한 위치에 내 장소를 만든 뒤(#312) **사진 추가(건너뛰기 가능)** 단계. 저장 응답에 저장 장소 id가 없어 다시 받은 저장 목록에서 장소 id로 찾습니다.
- 예전 `/places/[placeId]/photos`(최대 20장, mock `/me/places/{id}/photos`)는 삭제했고, 장소 상세의 '내 사진' 링크도 없앴습니다.
- mock: `mocks/handlers/places.ts`의 `POST · PUT · DELETE /saved-places/:id/photos`가 백엔드와 같은 계약 · 오류 코드(201 · 200, 404 `SAVED_PLACE_NOT_FOUND` · `SAVED_PLACE_PHOTO_NOT_FOUND`, 409 `SAVED_PLACE_PHOTO_LIMIT` · `PHOTO_ALREADY_ATTACHED`, 400 `MEDIA_PURPOSE_MISMATCH`)를 씁니다(`savedPlacePhotos.test.ts`).

### 8.10 크리에이터 신청·심사 화면

백엔드 계약은 [backend_blueprint.md](backend_blueprint.md)의 크리에이터 신청·심사 구현 현황, 공통 정책은 [common_blueprint.md](common_blueprint.md#517-크리에이터-신청과-심사-현재-구현)입니다. 화면 코드는 `app/(admin)/admin/creators`와 `app/(main)/(sub)/creator`에 있고, 회원 경로가 관리자 폴더를 import하지 않습니다.

**관리자.** 대기 탭은 `PENDING`, 완료 탭은 `REVIEWED`입니다. 카드 id는 신청 공개 UUID입니다. 채널·프로필·심사 시각·반려 사유가 없으면 그 줄을 만들지 않습니다. 로딩, 빈 목록, 오류를 구분합니다. 승인·반려 버튼은 세션 역할이 SUPER_ADMIN 또는 OPERATOR이고, 신청이 PENDING이며 `reviewable`이고, 요청 중이 아닐 때입니다. 역할을 아직 모르거나 알 수 없는 역할은 `조회만 할 수 있어요`입니다. STAFF는 크리에이터 메뉴 자체를 열 수 없습니다(#502). 역할은 맞지만 `reviewable`이 아니면 `이 신청은 지금 심사할 수 없어요`입니다. 완료 탭에는 심사 버튼이 없습니다. 승인은 `{ approve: true }`만 보냅니다. 반려는 ReasonSheet에서 사유를 정규화한 뒤 `{ approve: false, rejectReason }`를 보냅니다. 빈 값·공백·200자를 넘는 사유는 요청 전에 막습니다. 성공 토스트는 승인이 `{닉네임}님을 크리에이터로 승인했어요`, 반려가 `신청을 반려했어요`입니다. 반려 실패 시 시트와 입력은 남습니다. 별도 승인 확인창은 없습니다.

**대시보드.** 크리에이터 배지는 `GET /admin/creators/apply/count`만 사용합니다. 실패하면 `확인 불가`이고 0으로 바꾸지 않습니다. 0이면 배지를 숨깁니다. `mockOnlyApi()`일 때만 `useAdminSummary(true)`로 기존 합계를 냅니다. Mixed·Real은 summary 조회를 끄고 다른 건수를 `미연동`으로 두며, 환불·정산이 섞인 합계를 만들지 않습니다. 처리할 일의 링크는 유지합니다.

**관리자 틀 (#424).** 관리자 화면은 회원용 480px 열을 쓰지 않고 전체 폭입니다. 루트 레이아웃이 `data-admin`을 보고 폭 제한을 풉니다. 메뉴는 `AdminShell`의 왼쪽 패널(1024px 미만은 위쪽 가로 목록)이고, 목록 화면의 뒤로 가기는 넓은 화면에서 숨깁니다. 사용자와 콘텐츠는 표, 나머지 목록은 두 열 카드이며, 바텀시트는 가운데 창으로 뜹니다.

**통계 (#424, #428).** 첫 화면의 방문자, 전체 회원, 게시물, 장소, 일별 방문자는 `GET /admin/stats`(`useAdminStats`)를 씁니다. 불러오지 못하면 `확인 불가`로 두고 숫자를 만들지 않습니다. 응답은 `{ todayVisitors, totalUsers, totalFeeds, totalPlaces, dailyVisitors: [{ date, count }] }`(최근 14일, 오래된 날짜부터)입니다. 방문 기록은 `app/VisitBeacon.tsx`가 관리자 화면을 뺀 화면에서 하루 한 번 `POST /visits`로 보냅니다.

**회원.** `NONE`은 신청 안내와 버튼, `PENDING`은 심사 중, `REJECTED`는 사유와 재신청, `APPROVED`는 활동 중이고 추가 신청이 없습니다. `SUSPENDED`는 정지 안내와 신청 제한입니다. 조회 실패를 NONE으로 바꾸지 않습니다. 신청 폼은 분야, 소개 10자, 활동 계획, 선택 채널을 검사합니다. 빈 채널은 null입니다. 운영 정책 확인은 화면 체크이고 백엔드 약관 재동의(`TERMS_RECONSENT_REQUIRED`)와 다릅니다. 재신청 폼은 이전 소개·계획·분야를 채우지만 POST는 새 회차를 만듭니다. 이력 표시는 최신 회차를 상태 카드에 두고, 같은 id를 이력 목록에서 빼서 두 번 그리지 않습니다.

**계좌와 수수료.** `/creator/account`는 Mock-only가 아니어도 등록·조회·변경 화면을 엽니다. 저장은 `PUT /me/creator/payout-account`이고 본인 조회의 `account`로 마스킹 계좌와 `updatedAt`을 보여 줍니다. 계좌가 없으면 null입니다. 크리에이터 자격이 정지된 상태에도 본인 계좌를 변경할 수 있습니다. 바꾼 지 7일 이내면 안내만 하고 지급을 막지 않습니다. 신청 화면은 계좌가 없으면 등록 안내를 하고 제출을 막습니다. 서버 409 `PAYOUT_ACCOUNT_REQUIRED` 문구도 그대로 보여 줍니다. 승인 화면의 수수료율은 `GET /me/creator`의 `feeRate`입니다. null이면 30%로 채우지 않습니다. `/creator/earnings`만 Mock-only가 아니면 미연결 문구입니다. 계좌 조회 실패를 미등록으로 바꾸지 않습니다.

**캐시.** 공통 QueryClient의 `staleTime` 30초와 `refetchOnWindowFocus: false`는 바꾸지 않습니다. 크리에이터 목록·count·본인 조회만 `staleTime: 0`, `refetchOnWindowFocus: true`입니다. 관리자 키는 `creatorReviewKey`(`["admin","creator-applications"]`와 상태, count)입니다. 회원 키는 `creatorKey = ["me","creator"]`입니다. 심사 성공과 404·409는 목록과 count를 무효화합니다. 회원 신청 성공과 409, 계좌 저장 성공은 본인 조회를 무효화합니다. 키는 로그인 회원 범위이고 로그아웃이 QueryClient를 비웁니다. mutation을 자동으로 다시 보내지 않습니다. 관리자 401은 `/admin/`이라 회원 토큰을 재발급하지 않습니다. 관리자 로그아웃은 `["admin"]`만 지우고, 회원 로그아웃은 QueryClient를 비웁니다.

**중복 클릭.** `isPending`이 그려지기 전에 같은 클릭이 PATCH를 두 번 보내 200 다음 409가 났고, DB 자격은 1건이었습니다. `claimSubmit`이 진행 중 ref를 동기적으로 잡아 두 번째 호출을 거절합니다. 관리자는 `admin/creators/creatorReview.ts`, 회원은 `creator/_lib/creator.ts`에 각각 있고 `onSettled`에서 풉니다. 실제 회원 E2E에서 신청·재신청·승인 모두 클릭 2회에 요청 1회, 불필요한 409는 없었습니다.

**실행 모드.** Mock-only는 `BACKEND_URL`이 없고 `API_BASE_URL` 포트가 4000일 때입니다. 4000이 아닌 Mock은 Mock-only로 보지 않습니다. Mixed는 `BACKEND_URL`이 있고 `API_BASE_URL`이 Mock일 때, `next.config.ts`의 `BACKEND_PATHS`만 Boot로 갑니다. 크리에이터 경로는 count, 목록, `apply/:applicationId`, `POST /api/v1/creators/apply`, 정확한 `GET /api/v1/me/creator`, `GET`·`PUT /api/v1/me/creator/payout-account`, `GET /api/v1/me/creator/earnings`입니다. count가 `:applicationId`보다 앞입니다. `/api/v1/admin/:path*`, `/api/v1/me/creator/:path*`, `/api/v1/creators/:path*` 같은 와일드카드는 쓰지 않습니다. 클라이언트 `http`가 `/api/v1`을 붙입니다. 실제 오류를 Mock 성공으로 바꾸지 않습니다. `src/proxy.ts`는 Mixed·Real에서 `/api/v1/admin/summary`, 예전 `/api/v1/me/creator/account`를 메서드와 상관없이 404 `{ status, code: "NOT_FOUND", message: "아직 연결되지 않은 기능이에요." }`로 끊습니다. `/api/v1/me/creator/payout-account`는 끊지 않고 백엔드로 보냅니다. `Set-Cookie`는 없고 Mock으로 넘기지 않습니다.

**Mock 한계.** 정산과 수익 경로는 실제 응답 형식에 맞춥니다. 다만 회원 주체는 고정 `ME_ID`이고 OAuth가 아닙니다. 탈퇴 fixture는 없습니다. Mock 통과를 운영 인증이나 실제 DB 검증으로 적지 않습니다.

`/admin`, `/creator`, `/creator/account`, `/creator/earnings`는 요청마다 `connection()`으로 서버 환경 변수를 읽습니다. Next rewrite의 `BACKEND_PATHS`는 서버 기동 설정이고, 페이지의 Mock 전용 화면 여부와는 별개입니다. Mixed에서 `BACKEND_PATHS` 밖 경로로 Cookie와 CSRF가 Mock에 갈 수 있는 공통 문제는 이 기능의 개별 rewrite와 summary·account 차단으로 해결되지 않습니다.

**관리자 정산과 회원 수익 (#446).** Mixed에서 `/api/v1/admin/settlements`와 하위 경로, `/api/v1/me/creator/earnings`는 `BACKEND_PATHS`로 Spring에 전달합니다. 승인된 회원은 `/creator`에서 수익 요약, `/creator/earnings`에서 본인 판매·정산 상세를 조회합니다. 이 응답에는 구매 ID와 정산 ID를 넣지 않습니다. 관리자 정산 화면은 상태 필터, 미정산 누적, 판매 기간 집계, 연결 판매·감사 이력 페이지를 표시합니다. 목록 검색과 페이지는 URL에 반영됩니다. 상세만 마스킹된 계좌와 변경 경고를 표시합니다. 금융 쓰기 역할만 보류·해제를 사용할 수 있고, 처리 중 중복 클릭을 차단하며 409도 목록과 상세를 다시 조회합니다.

화면과 현재 페이지 CSV의 정산 금액은 세전입니다. 지급 절차가 확정되기 전에는 이체 파일, 이체 완료, 지급 처리 컨트롤이 표시되지 않으며 Mock 서버도 지급 요청을 거절합니다. [정산 API 계약](common_blueprint.md#522-유료-컬렉션-판매와-결제-및-구매)

### 8.11 웹 푸시 (FCM, #383)

계약은 [common_blueprint.md](common_blueprint.md) 5.21입니다. 서버가 FCM으로 보내고, 브라우저는 우리 서비스 워커가 받아 띄웁니다.

| 위치 | 하는 일 |
| --- | --- |
| `shared/push/webPush.ts` | Firebase SDK 경계. 받을 수 있는지(`pushSupport`), 권한(`pushPermission` · `requestPushPermission`), 서비스 워커 등록 + FCM 토큰(`getPushToken`). SDK는 토큰을 받을 때만 동적 import라 첫 화면 번들에 없음 |
| `shared/push/pushSupport.ts` · `deviceName.ts` | 순수 함수(+ 테스트): 설정값 없음 · iOS 홈 화면 앱이 아님 · API 없음 판정, userAgent로 기기 이름(`Chrome · macOS`) |
| `public/push-sw.js` | 서비스 워커(범위 `/`). `notification { title, body, tag }`를 띄우고 누르면 `data.link`(사이트 안 경로만) 열기. **포커스된 창이 있으면 띄우지 않음**(종 아이콘 · 대화 목록이 실시간으로 바뀜). 번들 밖 정적 파일이라 `src`를 쓰지 않음 |
| `features/push-device` | 이 브라우저 등록(`POST /me/devices`) · 해제, 등록 id를 `localStorage`(`pickong.pushDeviceId`)에 기억('이 기기' 표시 · 로그아웃 해제). `ThisDevicePushCard`(설정 화면 카드), `PushDeviceSync`(`(main)/layout.tsx`: 탭 · 하위 화면 모두. 이미 허용한 브라우저면 앱을 열 때 다시 등록) |
| `app/manifest.ts` · 루트 `appleWebApp` | 홈 화면에 추가했을 때 앱처럼 열림. iOS는 이때만 웹 푸시를 받음 |

- `firebase` · `firebase/*`는 `shared/push/` 밖에서 import하지 않습니다(ESLint, 지도 SDK · STOMP와 같은 경계). Firebase의 서비스 워커(`firebase-messaging-sw.js`)는 쓰지 않습니다. 설정값을 정적 파일에 넣지 않아도 되고, '앱이 앞에 있으면 띄우지 않음'을 직접 정할 수 있어서입니다.
- **권한은 '이 기기에서 알림 받기 → 켜기'를 눌렀을 때만** 묻습니다(iOS는 사용자 동작 안에서만 물을 수 있음). 처음 접속 때 자동으로 묻지 않습니다. 이미 허용한 브라우저는 `PushDeviceSync`가 조용히 다시 등록하므로 토큰이 바뀌거나 다른 계정으로 로그인해도 서버가 토큰 기준으로 맞춥니다. 서버가 마지막 사용 15일이 지난 기기를 지우므로(common 5.21), `PushDeviceSync`는 회원 화면 공통 레이아웃(`(main)/layout.tsx`)에 둬서 푸시를 눌러 바로 여는 대화방 · 게시물(`(sub)`)에서도 등록하고, 켜 둔 탭으로 돌아오거나(`visibilitychange`) 창에 포커스가 오면(`focus`) 하루에 한 번 다시 등록합니다(`shouldResync`, + 테스트).
- **권한이 바뀌면 새로고침 없이 반영합니다.** `onPushPermissionChange`(Permissions API의 change + 창 focus)로 카드가 바로 바뀌고, 허용된 상태가 되면(처음부터 · 사이트 설정에서 바꿈 · 켜기) 카드가 토큰을 다시 등록합니다. 차단했다가 다시 허용하면 브라우저가 푸시 구독을 새로 만들 수 있어서입니다. `PushDeviceSync`는 앱을 열 때와 하루에 한 번만 등록하므로, 권한이 바뀐 그 순간은 설정 화면의 카드가 다시 등록합니다.
- 개발 중 푸시가 안 오면 먼저 `chrome://gcm-internals`의 Connection State를 봅니다. `CONNECTED`가 아니면 FCM이 접수해도 브라우저에 오지 않으며, Chrome을 완전히 다시 시작하면 풀립니다(2026-12-03 확인).
- **로그아웃**(설정 메뉴 · 약관 재동의 화면)은 먼저 이 기기를 등록 해제하고 기억한 id를 지웁니다. 실패해도 로그아웃은 계속합니다.
- 디바이스 관리 화면은 **푸시를 받는 기기 목록**입니다(로그인 세션 목록이 아님). 기기별 켬/끔과 '목록에서 빼기'만 있고, 다른 기기 로그아웃은 세션 관리 기능으로 따로 만듭니다.
  - **이 기기를 목록에서 빼면** 등록 id를 지우고 `localStorage`에 뺀 표시(`pickong.pushOptedOut`)를 남겨, 알림 권한이 남아 있어도 `PushDeviceSync` · 카드가 자동으로 다시 등록하지 않습니다. '이 기기' 카드에서 다시 켜면 표시를 지웁니다. 로그아웃은 등록만 해제하고 표시는 남기지 않습니다(다음에 로그인한 계정은 자동 등록).
  - **다른 기기를 빼면** 서버에 해제 상태가 없어, 그 기기에서 권한을 허용한 채 앱을 다시 열면 다시 등록됩니다. 확인 시트가 이를 안내하고, 계속 받지 않으려면 스위치(기기별 끔)를 쓰라고 합니다.
- 앱 아이콘은 `public/icons`의 192 · 512px PNG와 maskable 512px(Android가 원 · 둥근 사각형으로 잘라도 그림이 남도록 여백을 더 둔 판)이고, 푸시 알림 아이콘도 192px을 씁니다. iPhone 홈 화면 아이콘은 `app/apple-icon.png`(180px, Next가 `<link rel="apple-touch-icon">`을 넣음)입니다. 브라우저 탭의 파비콘(`app/favicon.ico`)은 그대로입니다.
- mock(`mocks/handlers/account.ts`)도 5.21과 같은 계약이고(`devices.test.ts`), `BACKEND_URL`을 정하면 `/me/devices`는 `BACKEND_PATHS`로 백엔드에 갑니다. 실제로 푸시를 받으려면 백엔드에 `FIREBASE_CREDENTIALS`가 있어야 합니다.

## 9. 실제 파일 배치 예시

### 9.1 피드

```
app/(main)/feed/
├── page.tsx              # Server: 첫 페이지를 postQueries.feed()로 prefetch → HydrationBoundary
├── loading.tsx           # FeedCard 스켈레톤 3개
└── _components/
    ├── FeedList.tsx      # 'use client' useInfiniteQuery(feedQueries.feed()), 화면 끝에서 다음 페이지
    └── FeedEmpty.tsx     # Server: 팔로우한 사람이 없을 때 탐색으로 안내

widgets/feed-card/FeedCard.tsx      # 'use client' FeedCardView + LikeButton + SavePlaceButton
features/like-feed/                 # useMutation + 낙관적 업데이트, feedKeys 무효화
features/save-place/                # 찜콩 시트(저장 → 컬렉션 담기), savedPlaceKeys·collectionKeys 무효화
entities/feed/api/queries.ts        # feedQueries.feed() — 피드·프로필·장소 상세가 같은 key 체계 사용
entities/feed/ui/FeedCardView.tsx   # 표시 전용, actions slot
```

**흐름:** `page.tsx`(Server)가 첫 페이지를 가져와서 HTML을 바로 그림 → `FeedList`(Client)가 같은 query key로 이어받아 다음 페이지를 불러옴 → 각 카드는 `widgets/feed-card`.

| 수정 상황 | 바뀌는 파일 |
| --- | --- |
| 카드에 공유 버튼 추가 | `widgets/feed-card/FeedCard.tsx` 하나 (피드·프로필·장소 상세·탐색에 모두 반영) |
| 피드를 페이지 번호 방식으로 변경 | `feed/_components/FeedList.tsx` 하나 |
| 백엔드가 `likeCnt` → `likeCount`로 변경 | `entities/feed/api/dto.ts`, `mapper.ts` |
| 좋아요 실패 시 처리 변경 | `features/like-feed/useLikeFeed.ts` |

### 9.2 지도

```
app/(main)/map/
├── page.tsx                    # Server: searchParams(category, status) 읽기 → 내 저장 장소 prefetch
├── loading.tsx
├── _components/
│   ├── MyMap.tsx               # 'use client' Map + MarkerCluster + PlacePin. 선택된 장소는 useState
│   ├── MapFilterBar.tsx        # 'use client' 필터를 URL searchParams로 변경
│   ├── MapSearch.tsx           # 'use client' place-search + save-place를 이 페이지에서 조합
│   ├── SavedClusterSheet.tsx   # 확대해도 나뉘지 않는 저장 장소 묶음의 목록 (이미 받은 저장 장소, #437)
│   └── PlaceSummarySheet.tsx   # BottomSheet + PlaceCard + SavePlaceButton
└── _lib/
    ├── filterSavedPlaces.ts    # 카테고리·방문 상태 필터 (순수 함수)
    ├── filterSavedPlaces.test.ts
    ├── visitStatus.ts          # 방문 완료 ↔ 가고 싶은 곳 전환 (순수 함수). 장소 카드 · 선택 관리 버튼이 씀
    ├── visitStatus.test.ts
    ├── representatives.ts      # 줌 12~16: 칸마다 받은 후보를 그릴 순서로 늘어놓기, 보이던 장소 유지 (순수 함수)
    ├── representatives.test.ts
    ├── poiLayer.ts             # SYSTEM 장소를 작은 아이콘으로: 후보 → 자리 → 마커 (순수 함수)
    ├── poiLayout.ts            # 픽셀 좌표에서 아이콘 · 이름표 자리 정하기, 겹침 처리 (순수 함수)
    ├── poiDensity.ts           # 줌별 아이콘 간격
    ├── mapControls.ts          # 지도 위 버튼이 차지하는 자리 (이름표가 피할 곳)
    ├── savedPinClusters.ts     # 저장 핀 묶기: SYSTEM 대표 장소와 같은 격자 · 줌 기준, 화면 밖 핀 빼기 (순수 함수, #437)
    ├── savedPinClusters.test.ts
    └── representativeEval.test.ts  # 대표 장소 API 대조 · 측정 (환경변수가 있을 때만 실행, backend/scripts/map-eval/README.md)

shared/map/
├── index.ts                    # Map, MapMarker, MarkerCluster, LatLng, Bounds만 export
├── types.ts
├── Map.tsx                     # 'use client' 공개 컴포넌트 → NaverMapView 연결
├── MapMarker.tsx
├── MarkerCluster.tsx
└── naver/
    ├── loadNaverSdk.ts         # SDK 스크립트 1회 로딩
    ├── NaverMapView.tsx        # 실제 네이버 지도 구현
    └── convert.ts              # LatLng ↔ naver.maps.LatLng
```

**흐름:** 필터는 URL에 있으므로 서버가 처음부터 필터된 결과를 그릴 수 있고, 링크를 공유해도 같은 화면이 열립니다. 1차에는 저장 장소 수가 적으므로 전부 불러오고, 많아지면 `savedPlaceQueries.inBounds(bounds)`(지도 화면 범위 조회, 기획서 8.1)로 바꿉니다. 이때 바뀌는 곳은 `MyMap.tsx`와 `entities/place/api`뿐입니다.

**SYSTEM 대표 장소:** 줌 11 이하는 숨기고, 12~16은 격자 칸마다 실제 장소 한 곳까지, 17 이상은 칸과 관계없이 받은 장소를 모두 후보로 두고 겹치지 않는 만큼 그립니다(`systemPlaceView`). 두 조회를 `useSystemPlaces` 하나로 두어, 줌이 16↔17로 바뀔 때도 새 결과가 올 때까지 이전 장소가 남습니다.
- 고르기(`orderCandidates`): 서버가 칸마다 후보 최대 5곳을 순서대로 줍니다(common 5.32). 저장 · 게시물 핀으로 그리는 장소를 뺀 뒤 ① 화면 안의 가장 높은 등급 후보 중 이미 보이던 곳 ② 화면 안에서 가장 앞선 후보 ③ 화면 안에 없으면 가장 앞선 후보(화면 바로 밖) 순서로 늘어놓고, 자리가 겹치지 않는 첫 후보를 그립니다. 등급이 더 높은 후보가 화면에 들어오면 보이던 곳을 유지하지 않습니다.
- 기억하는 장소는 바로 앞 화면에서 그린 것뿐입니다. 저장 · 게시물 핀으로 그린 장소도 넣어, 저장을 취소하면 그동안 대신 보이던 장소보다 먼저 돌아옵니다. 카테고리 · 표시 범위(컬렉션 선택 포함) · 검색에서 고른 장소가 바뀌면 비웁니다. 저장 · 저장 취소 · 게시물 변경은 그 장소가 든 칸만 다시 고릅니다. 불러오는 동안(`isFetching`)에는 기억을 바꾸지 않습니다.
- 대표는 복합 건물로 묶지 않습니다(`groupComplexBuildings`의 `keepSingle`). 줌 17 이상의 건물 핀 · 개수 배지 · 목록은 그대로입니다.
- 검색에서 고른 장소는 표시 범위 · 줌과 관계없이 그립니다. 저장한 곳인데 필터로 빠졌으면 저장 핀으로 더합니다(`withPickedPlace`).
- 화면 전체의 마커 수 제한과 이름표 겹침 처리는 칸 크기(`mapGridZoom` · 서버 `MapGridPolicy`)와 섞지 않고 고른 뒤의 별도 단계로 둡니다(아래).

**SYSTEM 장소의 작은 아이콘과 겹침 처리:** 배경 지도에 섞이는 작은 아이콘과 이름으로 그리고, 서로 · 저장 · 게시물 마커와 겹치지 않게 합니다.
- 모습: `MapMarker`의 tone `symbol`(15px 아이콘, 배경 없는 12px 이름, 흰 외곽선, 누르는 영역 32px). 이 tone을 쓰는 화면만 바뀌고 다른 지도 화면은 그대로입니다. 색은 핀 색 토큰과 짝인 `--color-poi-*`(아이콘) · `--color-poi-title-*`(이름, 한 톤 진함)라 회원의 핀 색 설정을 같은 계열로 따라갑니다. 고른 장소는 기존 큰 원으로 그립니다. 줌 17 이상의 복합 건물은 안의 장소 한 곳을 이름으로 쓰고("그래커피 +2", 보이던 장소 우선) 누르면 지금처럼 목록을 엽니다.
- 우선순위: 고른 장소 → 검색에서 고른 장소 → 저장 장소 · 묶음 → 게시물 장소 → SYSTEM. 앞의 넷은 늘 그리고 자리를 먼저 차지하며, SYSTEM만 비켜 갑니다.
- 자리 정하기(`layoutPois`): 아이콘을 먼저 놓고(보이던 곳 → 칸 번호를 섞은 순서), 겹치면 같은 칸의 다음 후보, 모두 겹치면 그리지 않습니다. 그다음 이름표를 보이던 자리 → 오른쪽 → 왼쪽 → 위 → 아래로 시도하고, 모두 겹치거나 화면 끝 · 버튼에 걸리면 아이콘만 둡니다. 결과를 다시 넣어 계산하면 같은 결과가 나와야 합니다(화면이 렌더 중 상태로 기억하므로).
- 밀도: 개수를 정하지 않고 아이콘 사이의 최소 간격을 줌마다 둡니다(`poiDensity.ts`). 다음 줌의 간격은 두 배를 넘지 않아야 확대할 때 보이던 장소가 남습니다.
- 이름 글자: 12px 600, 약 1.5px의 부드러운 흰 외곽선. 모바일에서 읽히는 것을 우선해 정했습니다(배경 상자 · 그림자 없음). 크기 · 굵기 · 최대 폭 · 외곽선은 `markerSize.ts`의 `SYMBOL_TITLE` 한 곳에 두어 그리기 · 글자 폭 재기 · 겹침 계산이 같은 값을 씁니다. 앱 글꼴에는 600이 없어 지도 이름표용 `--font-map-label`을 따로 선언합니다(`app/layout.tsx`, 글꼴 파일은 앱 글꼴과 같음).
- 계산 시점: 지도가 멈췄을 때(idle)와 글꼴이 도착했을 때(`useLabelWidth`)만입니다. 새 범위의 장소를 받는 동안에는 이전 자리를 유지합니다. 한 변이 15km를 넘어 조회하지 않는 범위에서는 비우고(고른 장소 · 저장 핀은 유지), 범위 안으로 돌아오면 다시 조회합니다.
- 북쪽이 위인 지도를 전제로 합니다. 네이버 배경 지도의 이름표 위치는 SDK가 알려 주지 않아 피하지 못합니다.

**마커 기준점:** 마커의 크기와 기준점은 아이콘만으로 정합니다(`shared/map/naver/markerSize.ts`의 `markerIconBox`). 점 · 원은 가운데, 핀은 아래 끝이 좌표에 옵니다. 이름표는 그 크기 밖으로 넘치게 그려, 이름 길이나 이름표 유무로 위치가 달라지지 않게 합니다.

**저장 핀 묶기 (#437):** 저장 장소는 모두 받아 오지만 지도에는 화면 안(SYSTEM 조회와 같이 `quantizePlaceBounds`로 넓힌 범위)의 핀만 올리고, SYSTEM 대표 장소와 같은 칸으로 묶습니다(`map/_lib/savedPinClusters.ts`, 순수 함수).
- 격자: 백엔드 `MapGridPolicy.cellSizeAtZoom`과 같은 식(칸 크기 `2^(6-줌)`도, 위도는 메르카토르)으로 `floor(lng / 칸)` · `floor(메르카토르 위도 / 칸)`마다 묶습니다. 한 칸에 1곳이면 낱개 핀입니다. 줌은 `shared/map`의 `mapGridZoom`으로 맞춘 정수이고, SYSTEM 조회에도 같은 값을 `zoom`으로 보냅니다.
- 화면 가장자리: 범위에 걸친 칸은 화면 밖 부분까지 셉니다(백엔드 `MapCells`와 같음). 지도를 옮겨도 같은 칸의 개수와 위치가 바뀌지 않습니다.
- 겹침: 같은 장소(id)는 내 저장 → 게시물 → SYSTEM 순서로 한 번만 그립니다(`nearbyToShow.ts`). SYSTEM 대표 후보에서도 저장한 장소를 뺍니다.
- 줌: 17 이상은 모두 낱개 핀, 16 이하는 격자 묶음입니다. SYSTEM 핀은 11 이하에서 숨기지만 저장 핀은 사라지면 안 되므로 같은 격자로 계속 묶습니다.
- 묶음은 저장 핀(가고 싶은 곳) 색 숫자 원(`saved-cluster:` id)입니다. 누르면 그 범위로 확대하고, 확대해도 나뉘지 않으면(`isStackedCluster`) `SavedClusterSheet` 목록을 엽니다. 선택한 핀은 묶지 않습니다.
- 낱개 저장 핀은 크기 · 색(방문 상태별 저장 핀 색)을 그대로 두고, 원 안에 장소 카테고리 아이콘(`savedPinIcon`, SYSTEM 핀과 같은 아이콘)을 그립니다. 기타 · 모르는 카테고리는 기타 아이콘이 핀 모양이라 아이콘 없이 빈 원입니다. 숫자는 묶음 핀에만 쓰고, 저장 순서 번호는 보여 주지 않습니다(#490). 지도에는 `MapMarker.icon`으로 넘기고, 핀 색 설정의 미리 보기도 같은 모습입니다.
- 이유: 네이버 지도는 마커가 많을수록 마커를 떼고 붙이는 비용이 커져, 저장 장소가 많으면(시드 회원 1,523곳) '내 장소만' 검색 · 축소가 1초 넘게 멈췄습니다(#436).

| 수정 상황 | 바뀌는 파일 |
| --- | --- |
| 지도 제공자 교체 | `shared/map/` 내부만 |
| 핀 디자인 변경 | `entities/place/ui/PlacePin.tsx`, `categories.ts` (지도를 쓰는 모든 화면에 반영) |
| 필터 항목 추가 | `MapFilterBar.tsx`, `filterSavedPlaces.ts` |

### 9.3 일정 편집

> 처음 설계(시간표 계산 · 체류 시간 · 이동 시간 · 영업시간 점검)는 사용하기 답답하다는 피드백으로 걷어 냈습니다.
> 지금은 **순서만 정하고, 시간이 정해진 곳(영화 · 식당 예약 등)에만 고정 시간을 적는** 단순한 편집입니다.

```
app/(main)/(tabs)/plans/[planId]/
├── page.tsx
├── _components/
│   ├── PlanEditor.tsx          # 상태별 화면: 계획 중(편집) · 계획 완료(보기) · 다녀옴
│   ├── PlanList.tsx            # 드래그 앤 드롭 목록 (드래그 라이브러리는 여기서만 사용), 장소 사이 이동 어림값
│   ├── PlanMap.tsx             # 순서대로 번호 핀 + 경로 선, 일정 장소가 모두 보이게 범위를 맞춤
│   ├── RouteSuggestionSheet.tsx  # 동선 추천: 추천 순서 번호 핀 + 경로선 지도, 끌어서 고쳐 보기, 적용 (#395)
│   ├── RouteDraftList.tsx      # 동선 추천 시트의 작은 드래그 목록 (드래그 라이브러리)
│   └── sheets.tsx              # 장소 눌렀을 때 고정 시간 설정 · 일정에서 빼기, 장소 추가(저장한 곳 + 검색)
└── _hooks/
    └── usePlanEditor.ts        # 화면에 먼저 반영하고 뒤에서 저장 (낙관적 업데이트)

entities/plan/model/            # React import 금지. 입력 → 출력만 있는 순수 함수
├── types.ts        Plan { status: 'PLANNING' | 'UPCOMING' | 'DONE', items: PlanItem[] }
│                   PlanItem { place, fixedTime: 'HH:mm' | null, visited }
├── reorder.ts      moveItem · removeItem · setFixedTime · appendItem
│                   fixedTimeOrderIssue: 고정 시간이 목록 순서와 어긋난 곳 (막지 않고 안내만)
│                   applyOrder: 동선 추천 순서(항목 id)로 다시 늘어놓기, id가 맞지 않으면 null
│                   travelEstimate · totalTravelEstimate: 구간 · 전체 이동 어림값(직선거리)
├── share.ts        planShareText: 공유할 일정 문구 (일정은 본인만 열 수 있어 링크 대신 글)
└── *.test.ts
```

**흐름:**
1. 일정 만들기: 날짜 · 지역 → 갈 곳 고르기(저장한 곳 + 검색). 새 일정은 ‘계획 중’으로 만들어집니다.
   - 장소를 넣는 시트(일정 만들기 · 일정의 ‘장소 추가’ · 방문 기록의 ‘다른 곳 추가’)는 `features/place-search`의 `PlaceMultiPickerSheet`입니다. 검색창 아래 ‘전체 검색’ · ‘내가 저장한 장소’ 탭을 오가며 여러 곳을 체크해 한 번에 넣고, 이미 넣은 곳은 ‘추가됨’으로 막습니다. 처음 여는 탭은 ‘내가 저장한 장소’입니다(‘전체 검색’은 `MEMBER_MAP_BACKEND=1`이 아니면 mock이라, 실제 백엔드 연결에서 고른 장소는 404. #430). 방문 기록에서 ✕로 뺀 곳도 ‘추가됨’으로 막고 ‘되돌리기’로 되살립니다(다시 넣으면 원래 순서 · 고정 시간이 사라짐). 저장한 장소 탭은 저장한 곳 전체를 보여 주고 검색어로 거릅니다(`matchPlaces.ts`).
2. 계획 중: 핸들을 끌어 순서를 바꾸고, 장소를 누르면 고정 시간을 적거나 일정에서 뺍니다. 다 정하면 ‘계획 완료’.
   - **동선 추천 (#395):** 장소가 3곳 이상이면 목록 위에 전체 이동 어림값과 ‘동선 추천’ 버튼이 보입니다(저장 중에는 막음). 누르면 `RouteSuggestionSheet`가 `GET /plans/:id/route-suggestion`을 불러 추천 순서를 지도에 번호 핀과 경로선으로 그리고(모든 장소가 보이게 범위를 맞춤, `boundsOf`) "이동 약 N분 → M분"을 보여 주고, ‘이 순서로 바꾸기’를 눌렀을 때만 기존 장소 목록 저장(`PUT`)으로 반영합니다.
     - 시트의 작은 목록(`RouteDraftList`)을 끌어 옮기면 지도의 핀 번호 · 경로선과 이동 시간이 바로 바뀝니다. 이동 시간은 `totalTravelEstimate`로 브라우저에서 계산하고 서버를 다시 부르지 않습니다. ‘추천 순서로’로 되돌릴 수 있고, 손으로 옮긴 순서는 추천 규칙(1번 고정 · 고정 시간 순서)을 따르지 않으므로 고정 시간 순서가 어긋나면 안내만 합니다. 지도는 순서만 바뀌면 움직이지 않고 선만 다시 그립니다. 1번 장소는 옮기지 않고(출발지를 바꾸려면 그 장소를 맨 위로 옮긴 뒤 추천), 고정 시간이 있는 곳끼리는 시간 순서를 지킵니다. 더 짧은 순서가 없으면 “지금 순서가 가장 짧아요”. 지금 순서가 고정 시간 순서를 어겼으면 이동이 늘더라도 시간 순서를 맞춘 동선을 추천하고 그렇게 안내합니다.
   - **실제 도보 (#405):** 시트의 시간과 경로선은 순서마다 구간 API(`GET /plans/:id/route-legs?itemIds=`, `useRouteLegs`)로 받습니다. 2km 이하 구간은 카카오맵 도보 경로의 실제 걷는 시간 · 길이고, 더 멀거나 길을 못 찾으면 직선 어림(두 점)입니다. 지금 순서와 시트의 순서를 각각 받아 "이동 약 N분 → M분"을 보여 주고, 구간들의 경로를 이어(`routePath`) 지도에 그립니다. 끌어 옮긴 순서는 구간을 받기 전까지 직선 어림(`totalTravelEstimate` · 장소를 이은 선)으로 먼저 보여 줍니다. 순서마다 캐시하므로 되돌리면 다시 부르지 않습니다. 시간의 근거(모두 도보 · 일부 어림 · 모두 어림)를 아래에 안내합니다. 회원별 하루 도보 경로 조회(5번)를 다 썼으면(`walkingLimited`, #416) 새 구간은 직선 어림이라고 안내합니다.
   - **일정 화면 (#418):** 순서를 저장하면 서버가 그 순서의 실제 도보 구간을 7일 동안 일정에 남기고(`PlanDto.routeLegs`), 일정 화면은 `planRoute(items, routeLegs)`로 구간마다 저장 구간 또는 직선 어림을 고릅니다. 목록은 장소 사이에 "걸어서 N분"(저장 구간) · "이동 약 N분"(어림)을, 지도는 저장 구간의 실제 길을 그리고 모든 구간이 도보면 반투명 실선, 아니면 점선입니다. 위쪽 합계에 근거(카카오맵 도보 · 일부 직선 어림 · 직선거리 어림)를 적습니다. 장소 목록을 저장하면 응답으로 상세를 바꿔(`useUpdatePlanItems`의 onSuccess) 새 구간이 바로 보입니다. mock은 `routeLegs`가 늘 빈 배열입니다. 추천은 시트를 열 때마다 새로 계산하고(`useRouteSuggestion`, 시트를 열 때만 붙여 닫으면 캐시를 버림), 그사이 장소가 바뀌어 id가 맞지 않으면 적용하지 않고 다시 추천받게 합니다.
3. 계획 완료: 보기 전용. ‘계획 수정’으로 다시 계획 중이 되고, ‘방문 기록하기’로 이어집니다.
   - **날짜 바꾸기 (#495):** 계획 중 · 계획 완료 일정은 상태 옆의 날짜를 눌러 `DateSheet`(`_components/sheets.tsx`)에서 옮깁니다. `useChangePlanDate`가 `PUT { date }`를 보내고 응답으로 상세를 바꾼 뒤 목록(날짜순)을 다시 부릅니다. 상태는 그대로이고, 일정 알림은 새 날짜에 다시 옵니다(서버, common 5.16). 다녀온 일정은 날짜를 옮기지 않습니다. 장소 목록 저장 중에는 막습니다(두 응답이 엇갈려 날짜 응답의 이전 장소 목록이 화면을 덮지 않게).
4. 방문 기록: 다녀온 곳 체크(전체 선택 가능) + 일정에 없었지만 들른 곳 추가 → 일정이 ‘다녀옴’이 되고, 내 지도에 저장된 곳은 ‘방문 완료’. 핸들을 끌어 실제로 다닌 순서로 옮길 수 있고(`VisitRows.tsx`, 드래그 라이브러리), 체크하지 않은 곳은 ‘안 간 곳’으로 남고(자동으로 빼지 않음), ✕로 일정에서 뺄 수 있습니다. 추가한 곳이 내 지도에 없으면 기록하기 전에 “내 지도에 저장할까요?”를 묻고, ‘저장하고 기록하기’면 `POST /saved-places`로 먼저 저장합니다(서버는 저장하지 않은 곳을 저장하지 않음).
   - 다녀온 일정도 같은 화면(‘방문 기록 고치기’)에서 고칩니다: 실제로 다닌 순서로 옮기기, 계획과 다르게 들른 곳 추가, 계획했지만 안 간 곳 빼기. 순서 · 고정 시간 편집은 다녀온 일정에서는 막힙니다(409 `PLAN_DONE`). 기록에서 빼도 내 지도의 방문 표시는 되돌리지 않습니다(내 지도에서 직접 취소).
   - 줄 옮기기 · 체크 · 요청 본문(기록한 뒤의 장소 목록을 순서대로) · 저장 안 한 추가 장소 고르기는 `visits/_lib/visitRecord.ts`(+ 테스트)
5. 내 프로필 일정 탭의 예정 카드에는 공유 버튼과 ⋯ 메뉴(수정하기 · 삭제하기)가 있습니다.
6. 다시 쓰기 (#375): 다녀온 일정 화면의 ‘이 장소로 새 일정 만들기’ → `/plans/new?from={planId}`. 그 일정의 **장소만** 순서대로(안 간 곳 · 들른 곳 포함) 갈 곳 후보에 미리 넣고, 제목 · 날짜 · 지역 · 메모 · 고정 시간 · 방문 여부는 가져오지 않습니다. 후보는 2단계에서 빼거나 더한 뒤 보통의 `POST /plans`로 만듭니다(서버 변경 없음).

백엔드 연결 (#342). 계약 · 오류 코드는 common 5.19이고 mock(`mocks/handlers/plans.ts`)도 같습니다.

| API | 내용 |
| --- | --- |
| `GET /api/v1/plans` · `GET /api/v1/plans/:id` | 내 일정 목록(날짜순) · 상세. 남의 일정은 404 `PLAN_NOT_FOUND` |
| `POST /api/v1/plans` | `{ title, date, region, memo, items: [{ placeId, fixedTime }] }` → 계획 중 |
| `PUT /api/v1/plans/:id` | `{ items }` 순서 · 고정 시간 저장, `{ status: 'UPCOMING' \| 'PLANNING' }` 계획 완료 · 다시 수정, `{ date }` 날짜 바꾸기(#495). 다녀온 일정은 409 `PLAN_DONE` |
| `DELETE /api/v1/plans/:id` | 삭제 |
| `POST /api/v1/plans/:id/visits` | `{ items: [{ id, placeId, visited }] }` 기록한 뒤의 장소 목록을 순서대로. 목록에 없는 기존 항목은 빠지고, `id`가 없는 줄은 들른 곳으로 추가 |
| `GET /api/v1/plans/:id/route-legs?itemIds=` | 동선 구간 (#405) `{ legs: [{ fromItemId, toItemId, minutes, meters, estimated, path }], totalMinutes, estimated }`. 항목을 빠짐없이 순서대로, 아니면 400 `PLAN_ITEM_NOT_FOUND`. mock은 모두 직선 어림(`routeLegs`) |
| `GET /api/v1/plans/:id/route-suggestion` | 동선 추천 (#395) `{ itemIds, currentMinutes, suggestedMinutes, improved, estimated }`. DB는 바꾸지 않음. mock은 `mocks/lib/routeSuggestion.ts`(같은 규칙, 옮길 곳이 12곳을 넘으면 개선 단계 없이 가까운 곳부터) |

장소 검색(`GET /places/search`)은 `MEMBER_MAP_BACKEND=1`이 아니면 mock이라, 실제 백엔드에서 검색으로 고른 mock 장소를 넣으면 404 `PLACE_NOT_FOUND`입니다(#430). `MEMBER_MAP_BACKEND=1`이거나 저장한 장소로는 끝까지 동작합니다.

**테스트:** `entities/plan/model/*.test.ts` (순서 변경 · 고정 시간 순서 안내 · 동선 추천 적용 · 공유 문구), `visits/_lib/visitRecord.test.ts` (방문 기록 요청 본문), `mocks/handlers/plans.test.ts` (mock 계약), `mocks/lib/routeSuggestion.test.ts` (동선 추천 mock이 백엔드와 같은 결과).

---

### 9.4 관리자 지도 관리

제보 관리(`/admin/place-submissions`)와 다른 화면입니다. 제보는 회원이 올린 장소의 승인·반려이고, 지도 관리는 이미 있는 공용 장소의 조회와 SYSTEM 장소의 등록·수정·삭제입니다. API는 각각 다르며 제보 승인으로 만든 SYSTEM 장소는 같은 데이터 소스의 지도 관리와 회원 공개 지도에서 조회할 수 있습니다. 혼합 모드의 회원 지도가 Mock이면 실제 백엔드에서 만든 장소는 표시되지 않습니다.

관리자 지도와 사진 업로드는 [공통 API 계약](common_blueprint.md#511-관리자-지도-장소와-사진)을 따릅니다. 화면과 업로드 함수는 서버 실행 모드를 직접 판단하지 않습니다.

```text
frontend/src/app/(admin)/admin/places/
├── page.tsx                         # /admin/places
├── layout.tsx                       # 관리자 세션의 쓰기 권한 제공
├── new/page.tsx                     # /admin/places/new
├── [placeId]/page.tsx               # 상세. 수정은 ?mode=edit
├── _components/
│   ├── AdminPlacesScreen.tsx        # 목록. 뒤로가기는 routes.admin()
│   ├── AdminPlaceCard.tsx
│   ├── AdminPlaceCreateScreen.tsx
│   ├── AdminPlaceDetailScreen.tsx   # 상세와 수정
│   ├── AdminPlaceDetailView.tsx
│   ├── AdminPlaceForm.tsx
│   ├── AdminPlaceDeleteDialog.tsx
│   ├── PlaceLocationPicker.tsx      # 지도 중심 핀. shared/map 재사용
│   ├── BusinessHoursEditor.tsx
│   ├── HoursExceptionEditor.tsx
│   ├── PlacePhotoEditor.tsx
│   └── useDismissibleDialog.tsx     # Escape, 포커스 이동·복귀·순환
├── _api/
│   ├── dto.ts · mapper.ts · adminPlaceApi.ts · adminPlaceUpload.ts · queries.ts
└── _lib/
    ├── models.ts · validation.ts · businessHours.ts · hoursDraft.ts
    ├── diffAdminPlaceUpdate.ts · filterAdminPlaces.ts
    ├── uploadCache.ts · saveError.ts · writeAccess.tsx
frontend/mocks/
├── fixtures/adminPlaces.ts
├── lib/adminPlaces.ts · lib/adminPlaceMedia.ts
├── handlers/adminAuth.ts · handlers/adminPlaces.ts · handlers/adminPlaceMedia.ts
└── router.ts
```

`npm run dev`는 mock(`node --watch mocks/server.ts`, 포트 4000)과 Next를 함께 띄웁니다. 관리자 장소 Mock은 메모리라 프로세스를 다시 시작하면 초기 fixture로 돌아갑니다. 회원 장소(`mocks/db.ts`)와 저장소가 다릅니다.

**이동**

- 관리자 메인에서 지도 관리로 들어갑니다.
- 목록의 왼쪽 위 뒤로가기는 `router.back()`을 쓰지 않고 항상 `/admin`입니다. 검색 조건을 메인 주소에 붙이지 않습니다. 다른 관리자 화면의 뒤로가기는 바꾸지 않았습니다.
- 등록 성공과 등록 취소는 검색 조건 없는 `/admin/places`입니다.
- 수정 성공은 상세에 남고 `mode=edit`만 뺍니다. 토스트는 “장소를 수정했어요.”
- 상세에서 삭제하면 목록으로 가고, 상세·수정의 목록 복귀는 들어오기 전의 `q` · `category` · `source`만 유지합니다.
- 등록·수정 취소와 삭제는 확인창을 거칩니다. 변경이 없으면 확인창 없이 나갑니다.

**목록**

공개이고 삭제되지 않은 장소를 가져옵니다. 응답 배열을 화면에서 `q`(이름·주소), `category`, `source`로 거릅니다. 서버 페이지네이션이나 서버 검색은 없습니다. 전체 수·결과 수, 로딩, 빈 목록, 검색 없음, 오류·재시도, 사진이 없을 때의 대체 표시, 주소가 없으면 “주소 미등록”이 있습니다.

**조회와 쓰기 권한**

활성 PUBLIC 장소를 조회합니다. 쓰기는 확인된 SUPER_ADMIN·OPERATOR와 SYSTEM 장소에 한정합니다. STAFF와 비-SYSTEM 장소는 조회만 가능합니다. 비공개·삭제 장소의 상세는 404입니다. `?mode=edit` 직접 진입에도 같은 UI 제한을 적용하고 서버에서 다시 인가합니다.

`admin/layout.tsx`는 공통 `AdminSessionGate`를 사용합니다. Mock HTTP 서버와 백엔드 모두 CSRF 준비, 로그인, `/admin/auth/me`, 로그아웃 계약을 제공합니다. `writeAccess.tsx`는 서버 세션과 역할로 쓰기 권한을 판단합니다.

**폼**

등록과 수정이 `AdminPlaceForm`을 같이 씁니다. 이름, 주소, 카테고리, 좌표, 요일별 영업시간, 예외 영업시간, 대표 사진 한 장입니다. 카테고리는 카페, 식당, 사진 명소, 소품샵, 전시, 거리, 공원·산책, 명소, 역, 기타 열 가지입니다.

등록은 이름·주소·카테고리·유효한 좌표가 필수이고, 영업시간·예외·사진은 선택입니다. `sourceType` SYSTEM과 `visibility` PUBLIC은 서버가 정하므로 요청에 넣지 않습니다. 새 등록은 지도의 기본 중심을 자동으로 확정하지 않습니다.

수정은 저장된 값으로 시작하고, 바뀐 필드만 PATCH합니다. 변경이 없으면 저장이 꺼집니다. 저장된 주소가 null이면 주소를 비운 채 다른 항목을 고칠 수 있고, 있던 주소를 빈 칸으로 만들 수는 없습니다. 실패하면 입력과 고른 사진을 유지합니다. 수정을 취소하면 서버 값으로 돌아갑니다.

**좌표**

`shared/map`과 네이버 지도 SDK를 재사용합니다. Client ID는 `NEXT_PUBLIC_NAVER_MAP_CLIENT_ID`이고 문서에 값을 적지 않습니다. 지도 중심의 십자 핀과 확정 좌표는 다릅니다. “이 위치로 지정”을 눌러야 저장 좌표가 바뀌고, 지도를 옮기기만 해서는 바뀌지 않습니다. 수정 화면은 기존 좌표가 이미 확정된 상태로 시작합니다. 위도·경도를 직접 넣을 수 있고 범위는 위도 -90~90, 경도 -180~180입니다. 직접 입력은 지도 중심을 옮기지 않습니다. 중심 안내는 소수점 다섯 자리이고, 저장 값은 그 반올림으로 덮지 않습니다. 지도가 떠 있지 않아도 직접 입력으로 지정할 수 있습니다. 주소 검색과 역지오코딩은 없습니다.

브라우저에서 지도 축소(타일 줌 변경)와 직접 좌표 입력(표시만 바뀌고 타일은 유지)을 확인했습니다. 드래그로 중심을 옮긴 등록·수정은 그 전 검수에서 확인했습니다. 요청 원문 캡처 없이, 저장된 좌표가 화면의 확정 값과 같은지로 확인했습니다.

**영업시간**

일요일은 0이고 화면은 월요일부터 표시합니다. 미등록 요일은 행을 만들지 않습니다. 정기 휴무는 두 시간 0과 `closed: true`, 24시간은 0~1440입니다. 익일 종료는 1440을 넘을 수 있고 한 구간의 길이는 최대 1440분입니다. 예외는 ISO 날짜를 사용하며 예외 휴무의 두 시간은 null입니다. 한 요일과 한 날짜에는 각각 한 구간만 저장합니다.

**대표 사진과 API**

PR #216 후속 수정 전에는 Mock 발급의 `mock-UUID`와 실제 관리자 쓰기 주체 `admin:${sessionKey}`의 조합이 201 응답 직후 `MEDIA_INVALID_RESPONSE`를 일으켰습니다. 발급 핸들러와 업로더를 따로 검증해 이 조합을 놓쳤습니다. 현재는 두 서버가 같은 문자열 ID 계약을 쓰고, 인증부터 사진 재조회까지 연결한 회귀 테스트가 이 경로를 검증합니다.

관리자 인증·CSRF 준비 → 파일 검증 → 압축(`prepareImage`: 회원 사진과 같이 긴 변 1440px · WebP 1MB 목표 · EXIF 제거, 저장소 버킷 최대 1MB) → 압축본의 형식·크기로 미디어 발급 → 응답 ID·URL·헤더 검증 → 압축본 PUT → 확인 → 장소 POST 또는 PATCH → 장소 상세에서 사진 조회 순서입니다. 선택할 수 있는 파일은 JPEG·PNG·WebP 한 장, 1바이트~10 MiB입니다(원본 기준. 올리는 것은 압축본이고, 다시 시도할 때는 업로드 캐시에 둔 같은 압축본을 씁니다). 장소 쓰기는 확인된 `mediaId`를 보내고, 조회는 `imageUrl`을 읽습니다. Mock과 Spring은 이 흐름을 공유하며 PUT 목적지와 저장소 구현이 다릅니다.

| PUT 목적지 | 검증 |
| --- | --- |
| 동일 출처 | `/api/v1/admin/media/{mediaId}/upload`의 루트 상대 경로와 발급 ID가 정확히 일치해야 합니다. 단일 `token` 값은 base64url 43자이며, 추가 파라미터·경로 변형·인코딩을 거부합니다. Mock 서버는 토큰과 ID의 대응 및 5분 만료를 검사합니다. |
| 저장소 (S3 호환) | 설정(`NEXT_PUBLIC_ADMIN_MEDIA_UPLOAD_ENDPOINT`)과 정확히 일치하는 HTTPS origin, 그 주소의 경로 뒤 `/<bucket>/admin-places/<UUID>.<jpg·png·webp>` 경로, SigV4 필수 쿼리의 구조(지역은 형식만)를 검사합니다. 서명 대상 헤더에는 `host`, `content-length`, `content-type`, `if-none-match`가 포함되어야 합니다. 포트·사용자 정보·fragment, 다른 프로젝트 및 임의 외부 호스트를 거부합니다. 암호학적 서명 검증은 저장소가 수행합니다. |

PUT에는 검증한 주소 원문, 원본 `File`, 파일 MIME과 일치하는 `Content-Type` 및 `If-None-Match: *`만 전달합니다. 예상 외 헤더와 유효하지 않은 헤더 문자를 거부합니다. `credentials: "omit"`, `redirect: "error"`, `referrerPolicy: "no-referrer"`를 사용하며 토큰·서명 URL 원문은 로그나 검증 기록에 남기지 않습니다. 확인 응답의 ID, MIME, 크기 및 URL도 검사합니다.

**사진 재시도와 캐시**

같은 `File` 객체와 `admin:${sessionKey}` 조합에서 마지막 미디어 ID 또는 확정 결과를 재사용합니다. 이 주체는 프론트 재시도 캐시를 구분하며, 서버의 미디어 소유권은 관리자 계정에 속합니다. 파일 또는 관리자 세션이 바뀌면 이전 결과를 재사용하지 않습니다.

PUT 응답 유실·412·5xx는 먼저 확인을 호출해 수신 여부를 확인합니다. 객체가 미업로드 상태라면 재시도에서 새 티켓을 발급합니다. 일시적인 확인 실패는 기존 ID로 확인을 다시 시도할 수 있고, 미업로드·파일 불일치·실패 상태·소유권 또는 세션 오류는 해당 캐시를 지웁니다. 장소 저장만 실패하면 확정 결과를 다시 사용합니다.

변경 없는 사진은 PATCH에서 생략하고 제거는 `mediaId: null`, 교체는 새 `mediaId`를 보냅니다. `diffAdminPlaceUpdate`가 바뀐 필드만 고르며 시간 배열의 `[]`는 해당 시간 묶음 제거입니다. 실패 시 입력과 미리보기를 유지하고 저장 중 중복 요청을 막습니다.

| 구현 위치 | 역할 |
| --- | --- |
| `_api/adminPlaceUpload.ts`, `_lib/models.ts`, `_lib/saveError.ts` | 공통 업로드 검증·전송, 양의 Long ID 계약, origin 설정 오류 안내를 반영했습니다. |
| `_lib/uploadCache.ts`, `_lib/writeAccess.tsx` | 기존 파일·세션 캐시 구분과 쓰기 권한 판정을 재사용합니다. |
| `mocks/lib/adminPlaceMedia.ts`, `mocks/handlers/adminPlaceMedia.ts` | 티켓·소유권·상태를 관리하고 발급·바이너리 PUT·확인·이미지 GET을 처리합니다. |
| `mocks/lib/adminPlaces.ts`, `mocks/handlers/adminPlaces.ts` | 장소 사진 연결·점유 및 제한된 구형 이미지 쓰기를 처리합니다. |
| `mocks/handlers/adminAuth.ts`, `mocks/router.ts`, `next.config.ts` | 인증된 계정 전달, 미디어 발급 JSON 정수 파싱, rewrite와 PUT 개발 로그 제외를 담당합니다. `mocks/server.ts`의 기존 바이너리 우선 처리를 재사용합니다. |

**Query**

목록은 `["admin", "places", "list"]`, 상세는 `["admin", "places", "detail", placeId]`입니다. 등록·수정 성공은 상세를 갱신합니다. 삭제 성공은 상세 요청을 취소하고 해당 캐시와 목록 항목을 제거합니다. 성공한 쓰기는 관리자 목록과 회원 범위·클러스터 캐시를 무효화합니다. 실패 시 폼과 캐시를 보존합니다.

**회원 지도**

실제 지도 GET의 `PublicMapPlace`는 공개 UUID로 상세 화면을 엽니다. 상세 화면과 지도는 `/saved-places`로 저장과 취소를 처리하고 성공 시 상세·지도·저장 목록 캐시를 갱신합니다.

**화면**

관리자 화면은 가운데 최대 480px입니다. 로딩·오류·읽기 전용 안내, 삭제·작성 취소·수정 취소 확인창이 있습니다. 확인창은 `role="dialog"`, `aria-modal="true"`, 제목으로 이름을 붙입니다. Escape로 닫고, 열 때 포커스를 창으로 옮기며, 닫으면 열었던 버튼으로 되돌립니다. Tab·Shift+Tab은 창 안의 버튼에서 순환합니다. 요청 중에는 버튼이 꺼지고 Escape로 닫히지 않습니다. 이 순환은 지도 관리 확인창만 다룹니다.

390·768·1440에서 등록, 상세, 수정, 삭제 확인창을 재었습니다. 본문 가로 스크롤은 없었고, 768·1440에서 헤더 폭은 480px, 390에서는 390px이었습니다. 삭제 카드는 390에서 너비 350px로 화면 안에 있었습니다. 시각 디자인 전반을 픽셀 단위로 검수한 것은 아닙니다.

**검증**

Vitest로 API·DTO·변경 필드·사진 재시도·권한·캐시를 검증합니다. 격리된 Next → Spring Boot → PostGIS에서는 등록, 같은 UUID로 좌표·카테고리 이동, 소프트 삭제 후 공개 지도 제거와 저장 참조 보존을 검증했습니다. 실제 관리자 세션과 회원 상세는 격리 HTTP에서 검증합니다. 사진 등록·교체·제거는 Next rewrite를 거치는 Mock과 Edge에서 검증했습니다. 명령, 실행 결과와 실제 저장소 검증 범위는 [프론트 실행 가이드](frontend/README.md#관리자-장소-사진-검증)를 참고합니다.

---

## 10. 팀 개발자가 지켜야 할 아키텍처 규칙

### 배치
1. **새 코드는 가장 좁은 범위에서 시작합니다.** 페이지 `_components` → 공통 부모 → `features`/`widgets`/`entities` → `shared` 순서로, 두 번째 사용처가 실제로 생겼을 때만 올립니다.
2. **빈 계층 폴더나 빈 슬라이스를 미리 만들지 않습니다.**
3. **페이지 폴더 하나로 그 화면의 대부분을 찾을 수 있어야 합니다.** 화면을 고치려고 다섯 군데 이상을 열어야 한다면 배치를 다시 검토합니다.

### 의존
4. **아래 계층만 import합니다** (`app → widgets → features → entities → shared`).
5. **feature는 다른 feature를 import하지 않습니다.** 조합은 widget이나 페이지에서 합니다.
6. **슬라이스 밖에서는 `index.ts`로만 import합니다.** 내부 경로 import는 lint 오류입니다.
7. **형제 라우트의 `_` 폴더를 import하지 않습니다.** 공통 부모로 옮깁니다.

### Next.js
8. **`page.tsx`와 `layout.tsx`에 `'use client'`를 붙이지 않습니다.** Client Component는 말단에 둡니다.
9. **서버 전용 코드는 `*.server.ts` + `import 'server-only'`.** index에서 다시 export하지 않습니다.
10. **데이터를 가져오는 라우트에는 `loading.tsx`, 동적 라우트에는 `not-found.tsx`를 둡니다.**

### 데이터 · 상태
11. **컴포넌트는 `fetch`를 직접 호출하지 않습니다.** `entities/*/api` 또는 페이지 `_api`를 사용합니다.
12. **DTO는 `api/` 폴더 밖으로 나가지 않습니다.** 컴포넌트는 도메인 모델만 받습니다.
13. **TanStack Query는 8.3의 경우에만 씁니다.** 서버에서 한 번 그리면 끝나는 데이터는 props로 넘깁니다.
14. **Zustand store를 새로 만들려면 PR 설명에 8.2의 세 조건을 적습니다.**
15. **필터·탭·검색어처럼 공유 가능한 화면 상태는 URL에 둡니다.**

### 로직 · 외부 의존
16. **계산·검증 로직은 React를 import하지 않는 순수 함수로 작성하고, 바로 옆에 테스트를 둡니다.**
17. **단순 UI에는 UseCase·Port·Adapter 같은 추상화를 만들지 않습니다.** 인터페이스는 구현이 둘 이상일 때 만듭니다.
18. **`naver.maps`는 `shared/map/naver/` 밖에서 쓰지 않습니다.**

### 이름 규칙

| 대상 | 규칙 | 예 |
| --- | --- | --- |
| 슬라이스 폴더 | kebab-case | `save-place`, `feed-card` |
| 컴포넌트 파일 | PascalCase | `SavePlaceButton.tsx` |
| 그 외 파일 | camelCase | `businessHours.ts`, `useSavePlace.ts` |
| 테스트 | 대상 파일 옆 `*.test.ts(x)` | `timeline.test.ts` |
| 서버 전용 | `*.server.ts` | `session.server.ts` |

### 5명 협업

담당 영역을 나누면 각자 자기 라우트 폴더와 엔티티 안에서 대부분의 작업이 끝납니다.

| 담당 | 영역 |
| --- | --- |
| A — 피드·게시물 | `feed/`, `posts/`, `widgets/feed-card`, `features/like-feed`, `entities/feed` |
| B — 지도·장소·컬렉션 | `map/`, `places/`, `collections/`, `features/save-place`, `features/place-search`, `entities/place`, `entities/collection`, `shared/map` |
| C — AI 링크 가져오기 | `import/` |
| D — 일정 | `plans/`, `entities/plan` |
| E — 공통·인증·프로필 | `(auth)/`, `(main)/_components`, `users/`, `settings/`, `explore/`, `features/follow-user`, `features/block-user`, `entities/user`, `shared/` |

- 여러 사람이 함께 쓰는 `entities/`, `widgets/`, `features/`, `shared/`는 `CODEOWNERS`로 담당자 리뷰를 필수로 합니다.
- 계층 간 이동(승격·강등)은 기능 변경과 분리된 PR로 올립니다.

### 이 구조가 7가지 질문에 답하는 방식

| 질문 | 답 |
| --- | --- |
| 페이지 관련 파일을 쉽게 찾는가? | 페이지 전용 코드는 그 라우트 폴더 안에 있음. 밖에 있는 것은 `index.ts` import로 출처가 드러남 |
| 한 기능 수정이 다른 기능에 영향을 덜 주는가? | feature 간 import 금지, DTO 변경은 mapper에서 멈춤, 지도 SDK는 폴더 하나 |
| 5명이 동시에 개발하기 편한가? | 라우트·엔티티 단위로 담당이 나뉘고, 공유 영역은 CODEOWNERS로 관리 |
| 기능이 커져도 구조가 무너지지 않는가? | 승격 사다리라는 하나의 규칙으로 새 코드 위치가 정해짐. 계층은 필요할 때만 늘어남 |
| 공통화 때문에 결합도가 높아지지 않는가? | 두 번째 사용처가 실제로 생겨야 승격. 한 곳에서만 쓰이면 다시 내림 |
| 새 개발자가 이해하기 쉬운가? | 계층 5개, 규칙 18개. 대부분은 lint가 알려줌 |
| 테스트하기 쉬운가? | 핵심 규칙은 순수 함수, API는 MSW 핸들러 하나로 개발과 테스트에서 함께 사용 |

---

## 부록 B. 라우트 맵

| 경로 | 화면 | 접근 | 주요 렌더링 | 단계 |
| --- | --- | --- | --- | --- |
| `/` | 시작 화면. 로그인 상태 표시 쿠키(`pickong_session`)가 있으면 `/feed`로 (#552) | 공개 | Server(요청마다, 쿠키 확인) | 연동 |
| `/login`, `/signup` | 로그인 · 회원가입 통합(카카오 · Google) · 최초 가입 온보딩(아이디 → 프로필 사진 · 이름(선택) → 약관). 온보딩은 서버의 임시 가입 세션이 기준이라 새로고침 · 재접속에도 상태가 유지되고, 세션이 없으면 `/login`, 이미 가입했으면 `/feed`로. `/login`은 로그인 상태 표시 쿠키가 있으면 `/feed`로 보내되, 실패 안내(`?error=`)가 붙어 오면 보내지 않음 (#552) | 공개 | Server + 폼(Client) | 껍데기 |
| `/feed` | 팔로잉 · 추천 피드. 이 기기에서 처음 열면 추가 메뉴를 열고 화면을 어둡게 한 뒤, 지도 버튼과 게시물 올리기 · 장소 직접 추가 · AI 링크로 가져오기에 점을 찍고 짧은 문구를 곡선으로 함께 이음. 어두운 곳을 누르면 추가 메뉴도 닫고 `pickong:feed-guide-4`에 남기고 다시 보지 않음. **보던 곳 기억 · 홈 재탭 (#612):** 다른 탭이나 게시물 상세에 갔다 돌아오면 마지막으로 보던 탭(팔로잉 · 추천)과 탭 · 지역별 스크롤 위치로 돌아옴(`_lib/feedViewMemory`, 메모리에만 두어 새로고침하면 사라짐, 기억한 위치에 못 닿으면 맨 위). 하단바 홈 링크는 `scroll={false}`. 홈 탭을 다시 누르면 스크롤돼 있을 때는 맨 위로만, 이미 맨 위면 새로고침 한 번(`_lib/homeReselect`). `PullToRefresh`의 `refreshSignal`은 한 번만 처리 | 로그인 | Server prefetch + 무한 스크롤(Client) | 껍데기 |
| `/explore` | 탐색 | 공개 | Server + 버튼(Client) | 껍데기 |
| `/search` | 통합 검색: 게시물 · 사용자 · 컬렉션 탭(장소 탭 없음. 장소는 지도에서 검색). 주소는 `?tab=&q=`(규칙 15, `tab`은 `post` · `user` · `collection`). `tab`은 원래 탭, `q`는 입력 그대로(`@` 포함)이고, 보이는 탭은 `q`로 정함: 맨 앞이 `@`면 사용자 탭, `@`를 지우면 원래 탭으로. 서버에는 `@`를 떼고 보내고 `@`만 있으면 검색하지 않음. `@`로 찾는 중에 게시물 · 컬렉션 탭을 누르면 `@`를 떼고 그 탭으로. 규칙은 `search/_lib/searchQuery.ts`(#371). 계약은 common 5.20 | 로그인 | Client | 백엔드 연동(#371 · #372). 호출은 엔티티의 `search`(`userApi` · `postApi` · `collectionApi`), mock은 오타 · 초성 없이 포함 검색만(common 5.20) |
| `/map` | 나만의 지도 | 로그인 | Server prefetch + 지도(Client) | 껍데기 |
| `/posts/new` | 게시물 작성. 이 기기에서 처음이면 화면마다 그 자리들을 점과 선으로 함께 비춤. 사진 고르기, 이어서 항목 정리와 본문 · 공개 범위 · 미리보기 · 게시하기(한 화면, #650). 어두운 곳을 누르면 그 화면은 지나고, 안내를 닫지 않은 채 다음 화면으로 가면 그 화면 안내를 보여 줌. 이전 화면으로 돌아가도 지난 안내는 다시 열지 않음. 마지막까지 보면 `pickong:post-guide-3`에 남김. 수정 화면에는 나오지 않음 | 로그인 | 폼(Client) | 껍데기 |
| `/posts/[postId]/edit` | 게시물 수정 (내 글만, #327) | 로그인 · 작성자 | 폼(Client, 작성 화면 재사용) | 연동 |
| `/posts/[postId]` | 게시물 상세. 댓글 시트의 댓글마다 오른쪽 위 ⋯ 메뉴: 내 댓글은 수정 · 삭제(이름 옆에서 한 번 더 확인), 남의 댓글은 신고(`ReportSheet`), 삭제된 댓글은 메뉴 없음. `?comment=댓글id`(알림, #319)면 댓글 시트를 열고 그 댓글(답글이면 원래 댓글과 함께)을 맨 위에 강조 (`useCommentThread`) | 공개 | Server + 좋아요·댓글(Client) | 껍데기 |
| `/places/[placeId]` | 장소 상세 | 공개 | Server + 찜·지도(Client) | 껍데기 |
| `/places/custom/new` | 커스텀 장소 등록 | 로그인 | 폼 + 지도(Client) | 2차 |
| `/collections` | 내 컬렉션 목록. 유료 카드에 판매 중·판매 중지 표시 | 로그인 | Server | 연동 (#146 · #352) |
| `/collections/new` | 컬렉션 생성. 승인 크리에이터만 유료 가격 입력. 유료는 전체 공개 | 로그인 | 폼(Client) | 연동 (#352) |
| `/collections/[collectionId]` | 컬렉션 상세 (공유 링크). 소유자는 장소 추가·수정·순서 변경(#146)과 판매 시작·중지·재개·가격 변경. 유료 비소유자의 미리보기와 잠긴 장소 수, 구매 버튼은 서버 응답에 따름. 저장하지 않고 순서 변경을 나가면 확인. 프로필 컬렉션 탭(본인)에는 컬렉션 만들기 버튼 | 공개 | Server + 지도·찜(Client) | 연동 (#146 · #352, 구매 제외) |
| `/collections/[collectionId]/versions` | 판매 버전 목록(최신 버전부터, 번호 · 날짜 · 제목 · 설명 · 장소 수). 진입은 컬렉션 상세의 판매 영역(유료 소유자) '판매 버전 보기'. 팔린 적 없으면 빈 화면 | 로그인 · 소유자 | Server + 목록(Client) | 연동 (#290, common 5.22) |
| `/collections/[collectionId]/versions/[versionNo]` | 판매 버전 상세: 구매 당시 제목 · 설명과 장소(순서 · 카테고리 · 주소 · 전화 · 사진 · 설명 · 영업시간). 번호가 1 이상 정수의 표준 표기가 아니면 `not-found` | 로그인 · 소유자 | Server + 상세(Client) | 연동 (#291, common 5.22) |
| `/import` | AI 외부 링크 가져오기 | 로그인 | 단계별 흐름(Client) | 백엔드 연결 (#333, `/place-imports`) |
| `/plans` | 일정 목록 → 내 프로필 일정 탭(`/users/[username]?tab=plans`)으로 이동 | 로그인 | Client 이동 | 껍데기 |
| `/plans/new` | 일정 생성 (날짜·제목 → 상세로 이동) | 로그인 | 폼(Client) | 껍데기 |
| `/plans/[planId]` | 일정 상세 · 편집 · 점검 | 로그인 | Server 조회 + 편집기(Client) | 껍데기 |
| `/users/[username]` | 프로필 | 공개 | Server + 팔로우(Client) | 껍데기 |
| `/users/[username]/followers`, `/following` | 팔로워 · 팔로잉 | 공개 | Server + 팔로우(Client) | 1차 |
| `/messages` | DM 대화 목록 | 로그인 | Client (실시간 구독, 8.8) | 1:1 · 그룹 · 사람 검색 백엔드 연동 (#372) |
| `/messages/[conversationId]` | DM 대화방 | 로그인 | Client (실시간 구독, 8.8) | 1:1 백엔드 연동 (첨부 보내기 미지원) |
| `/messages/[conversationId]/shared` | 대화방에서 공유한 이미지 · 장소 모아 보기 (`?tab=images\|places`) | 로그인 | Client (무한 스크롤) | 백엔드 연동 |
| `/notifications` | 알림: 최근 순 20개씩 무한 스크롤, 종류별 문구 · 이동(팔로우 → 프로필, 게시물 좋아요 → 게시물, 댓글 종류 → `routes.postComment`로 게시물 + 댓글 시트 맨 위에 그 댓글 강조, 일정 알림 → 일정. 일정 알림은 한 사람이 없어 프로필 사진 대신 달력 아이콘이고 "내일 “제목” 일정이 있어요." 한 문장, #479), 누르면 읽음, '모두 읽음'. 홈 종 아이콘 점은 안 읽은 수 + 실시간(8.8) | 로그인 | Client | 백엔드 연동 (#319, common 5.16) |
| `/settings`, `/settings/profile` | 설정 · 프로필 편집 (프로필 사진 · 아이디 변경 · 이름 · 소개 · 활동 지역) | 로그인 | 폼(Client) | 1차 |
| `/settings/inquiries` | 문의 접수: 유형 필수 선택과 내용 입력 | 로그인 | 폼(Client) | 연동 (#556) |
| `/settings/inquiries/mine` | 내 문의 20건씩 페이지 조회와 취소 | 로그인 | Server + 목록(Client) | 연동 (#556) |
| `/settings/inquiries/mine/[inquiryId]` | 본인 문의 상세와 접수 중 문의 취소 | 로그인 · 작성자 | Server + 상세(Client) | 연동 (#556) |
| `/settings/blocks` | 차단한 계정: 최근 차단순 20명씩 무한 스크롤(`GET /me/blocks`), 회원마다 [차단 해제]. 차단 · 해제 요청과 "이미 원하는 상태면 성공" 판단은 프로필 ⋯ 메뉴와 같은 `features/block-user`(#179) | 로그인 | Client | 1차 |
| `/settings/visibility` | 기본 공개 범위(#482): 새 게시물 · 새 컬렉션의 처음 공개 범위를 따로 고르면 바로 저장(`GET · PUT /me/default-visibility`). 게시물 작성 · 컬렉션 만들기 · 장소 저장 중 바로 만드는 컬렉션이 이 값으로 시작하고, 불러오는 동안은 게시 · 만들기를 막음(실패하면 둘 다 비공개로 시작하고, 게시물은 공개 범위 아래에 안내). 장소 저장 중 컬렉션을 만들 때는 무엇으로 만들어지는지 입력칸 아래에 보여 줌 | 로그인 | Client | 1차 |
| `/settings/location` | 위치 권한(#482): 브라우저 권한 상태(Permissions API, 바뀌면 따라감) · 요청 버튼(아직 묻지 않았을 때) · 거부했을 때 브라우저별 바꾸는 방법 · '지도를 열 때 내 위치로 이동'(이 기기 localStorage, 끄면 지도 첫 진입에 위치를 읽지 않고 '내 위치' 버튼으로만 읽음). 위치는 서버에 저장하지 않음 | 로그인 | Client | 1차 |
| `/settings/login-methods` | 로그인 수단 관리: 카카오 · Google 연결 · 해제 | 로그인 | Client | 껍데기 |
| `/settings/agreements`, `/notifications`, `/devices`, `/withdraw` | 약관 및 동의 관리 · 푸시 알림 설정(이 기기에서 받기, 8.11, 일정 알림 시각 전날 · 당일 + 정각 6~23시 #479) · 푸시를 받는 기기 관리(`/me/devices`, #383) · 회원 탈퇴(`POST /me/withdrawal`, 30일 유예 안내) | 로그인 | Client | 껍데기 |
| `/terms/[type]` | 약관 전문 (`service` · `privacy` · `marketing`) | 공개 | Client | 껍데기 |
| `/terms/consent` | 바뀐 약관 재동의 (`?next=` 동의한 뒤 돌아갈 찜콩 안 경로, 없으면 피드). 로그인 직후 서버가 보내거나, 403 `TERMS_RECONSENT_REQUIRED`를 받으면 QueryClient가 보냄. 고정 경로라 `[type]`보다 먼저 맞음 | 로그인 | Client | 1차 |
| `/account/restore` | 탈퇴 취소. 탈퇴 유예 중(30일 안)인 회원이 로그인하면 서버가 탈퇴 취소 쿠키(10분)와 함께 보냄. 취소하면 세션을 받고 피드로, 유지하면 시작 화면으로. 쿠키가 만료되면 `/login?error=RESTORE_SESSION_EXPIRED` | 탈퇴 취소 쿠키 | Client | 1차 |
| `/tags`, `/tags/[name]` | 내 태그 검색(`?q=`) · 태그별 장소 | 로그인 | Client | 껍데기 (보류 기능, mock만) |
| `/places/[placeId]/submit` | 내 지도에서 본인 장소 제보 | 로그인 | Server + 폼(Client) | Mock · 백엔드 연동 (#311) |
| `/places/[placeId]/tags` | 저장한 장소의 개인 태그 편집 (개인 사진은 아래 '저장 장소 사진'. 예전 `/places/[placeId]/photos`는 #301에서 삭제) | 로그인 | Client | 껍데기 |
| `/places/mine`, `/places/[placeId]/edit` | 직접 등록한 장소 목록 · 수정 · 삭제 | 로그인 | 폼(Client) | 목록(#506) · 수정(#507) · 삭제(#508) 백엔드 연결(수정 화면은 `MEMBER_MAP_BACKEND=1` 필요) |
| `/creator`, `/creator/apply`, `/creator/account`, `/creator/earnings` | 크리에이터 홈 · 신청 · 계좌 · 수익. 신청·결과·정산 계좌와 본인 수익은 실제 API | 로그인 | Client | 신청·심사·계좌·수익 연동 (8.10) |
| `/checkout/[collectionId]` | 컬렉션 결제 준비 · Toss 카드 결제창 | 로그인 | Server + Client | 테스트 클라이언트 키로 연동 (8.6) |
| `/checkout/success`, `/checkout/fail` | 승인 요청·결제 결과 확인 | 로그인 | Server + Client | 결제 API 연동 (8.6) |
| `/purchases`, `/purchases/[purchaseId]`, `/purchases/[purchaseId]/snapshot` | 본인 구매 내역 · 상세 · 스냅샷 열람 | 로그인 | Server + Client | 구매 API 연동 (8.6) |
| `/purchases/[purchaseId]/refund` | 본인 환불 신청·상태 조회 | 로그인 | Server + Client | 실제·Mock API (8.6) |
| `/messages/groups`, `/messages/groups/new`, `/messages/groups/[groupId]` | 그룹 채팅 목록(DM 목록에서 그룹만) · 만들기(팔로잉 · 사람 검색에서 초대) · 설정(이름 변경 · 초대 · 알림 끄기 · 나가기). 그룹 대화방은 `/messages/[conversationId]`(ChatScreen 재사용) | 로그인 | Client | 백엔드 연동 (#202) |
| `/admin` | 관리자 메인. 지도 관리 목록의 뒤로가기는 방문 기록과 관계없이 여기로 옵니다. 크리에이터 대기 건수는 count API. Mock-only만 summary 합계를 쓰고 Mixed·Real은 미연동 | 관리자 세션 | Client | count 연동 (8.10) |
| `/admin/inquiries` | 최근 문의 100건 조회, 처리 완료, 세부 문제와 원인 분류, 개선 과제 생성과 연결 | 관리자 세션 | Client | 연동 (#556, VOC 분류) |
| `/admin/refunds` | 환불 대기·완료 목록, 승인·반려, 결제 취소 진행 상태 | 관리자 세션 | Client | 실제·Mock API (8.6) |
| `/admin/creators` | 크리에이터 심사. 대기·완료 탭, 공개 UUID 카드, 승인·반려 | 관리자 세션 | Client | 실제 API (8.10) |
| `/admin/places` | 지도 관리 목록. 이름·주소 검색과 카테고리·출처 필터(`q` · `category` · `source`)는 화면에서 거르고 URL에 둡니다 | 관리자 세션 | Client | 껍데기 |
| `/admin/places/new` | SYSTEM 장소 등록. 성공·취소는 검색 조건 없는 목록으로 | 관리자 세션 | 폼 + 지도(Client) | 껍데기 |
| `/admin/places/[placeId]` | 장소 상세. `placeId`는 공개 UUID. 수정은 같은 주소의 `?mode=edit`이고 별도 `/edit`는 없습니다. 상세·수정에서 목록으로 돌아올 때 `q` · `category` · `source`를 유지합니다 | 관리자 세션 | Client | 껍데기 |
| `/admin/**` | 관리자: 신고 처리 · 사용자 제재 · 게시물 관리 · 환불 API 연결. 정산 조회와 보류·해제 API 연결. 지도 관리만 뒤로가기를 `/admin`으로 고정합니다 | 관리자 계정 | Client | 관리자 세션 연결, 컬렉션은 후속 |
| `/dev/splash` | 개발 전용 스플래시 미리보기: 다시 재생 · 느리게(0.5x · 0.25x) · 시점 고정(`?t=ms`) · 마지막 화면 유지. 운영 빌드에서는 `notFound()`. 실제 진입 흐름은 개발 환경에서 아무 주소에 `?splash` | 개발 환경 | Client | 개발 도구 |

**하단 탭 (모바일 우선):** 홈(`/feed`) · 내 지도(`/map`, `/collections`) · ➕ · DM(`/messages`) · 프로필(`/users/[username]`, 일정 탭 포함).
➕는 게시물 올리기(`/posts/new`) · 장소 직접 추가(`/places/new`) · AI 링크로 가져오기(`/import`) 세 갈래로 분기합니다. 탐색은 홈의 ‘추천’ 탭과 통합 검색(`/search`)이 대신합니다.
하단 탭이 있는 화면은 `app/(main)/(tabs)`, 뒤로가기 중심의 세부 작업 화면은 `app/(main)/(sub)`에 둡니다 (URL에는 영향 없음).
관리자 화면은 회원 화면과 섞이지 않도록 `app/(admin)/admin`에 둡니다. 실제 관리자 모드는 `/admin`에서 회원과 분리된 아이디·비밀번호 로그인을 사용합니다. Mock에서도 별도 관리자 계정으로 로그인합니다. `BACKEND_URL` 설정 시 사용자 제재(`/admin/users/**`)·게시물 관리(`/admin/feeds/**`)·신고 처리(`/admin/reports/**`) API를 백엔드로 전달합니다. 관리자 인증이 필요하면 관리자 로그인 폼을 표시합니다. 관리자 401은 회원 세션의 재발급과 연결하지 않습니다. 게시물·댓글 숨김과 사용자 제재 액션은 구현되어 있습니다. 컬렉션 제재·숨김은 기반 구현 전까지 버튼을 비활성화하고 기각만 허용합니다. mock과 서버 모두 선택한 신고만 닫고, 같은 대상의 다른 신고는 그대로 둡니다. 카드 제목은 스냅샷 첫 줄이고, 스냅샷이 없으면 현재 첫 줄입니다. 썸네일은 스냅샷 이미지만 쓰고, 링크는 공개(`LIVE`)일 때만 보여 줍니다. 스냅샷 본문이 있으면 `modified`와 관계없이 `신고 당시 전체 본문 보기`로 접어 두고, 펼치면 `신고 당시 본문`에 저장된 문자열을 줄바꿈 그대로 보여 줍니다. 빈 문자열은 `신고 당시 내용 없음`이고, 스냅샷이 없거나 본문이 null이면 버튼을 만들지 않습니다. `modified`가 true일 때만 게시물·댓글은 `본문 변경 감지`, 그 외는 `내용 변경 감지`와 현재 본문을 보여 줍니다. 현재 본문이 빈 문자열이면 `현재 내용 없음`입니다. false와 null에는 변경 감지와 수정되지 않았다는 문구를 두지 않고 현재 본문도 보여 주지 않습니다. 펼침은 신고 카드마다 따로입니다. mock 비교는 서버와 같고 `textScope`는 응답에 없습니다. mock은 컬렉션이 있으면 제목을 보여 주고 비교하지 않으며, 서버는 컬렉션 테이블이 없어 `UNAVAILABLE`입니다. `LIVE`가 아니면 배지를 붙입니다. 숨김은 경고색이고, 삭제됨과 확인할 수 없음은 중립색입니다. 이미 처리된 신고를 다시 닫으면 목록을 다시 불러오고 시트를 닫습니다. 회원 신고 접수 UI와 회원용 `/api/v1/reports` mock · 연동은 없습니다. 게시물 `더 보기`는 신고 입구가 아니고, 접수 API가 있어도 화면이 없어 `BACKEND_PATHS`에 추가하지 않습니다. 관리자 신고 화면은 기존 계약으로 연결하며 처리 성공·404·409 시 관리자·게시물·댓글 캐시를 갱신합니다. 실제 서버 세션은 통합 HTTP에서 검증합니다. 관리자 브라우저 E2E는 별도로 수행합니다.

---

관리자 게시물 상세(`/admin/contents/[feedId]`, #578)는 `GET /admin/feeds/{id}`로 비공개 · 숨긴 게시물도 보여 줍니다. 관리자 계정은 회원 세션이 없어 회원 화면(`/posts/*`, `/users/*`)을 열면 소셜 로그인으로 가므로, 관리자 화면의 링크는 관리자 화면 안으로만 겁니다. 최근 활동의 게시물 · 댓글은 게시물 상세, 가입은 회원 목록 검색(`/admin/users?q=아이디`)으로 갑니다(`_lib/activity.ts`). 게시물 목록의 '상세 보기'도 같은 상세로 갑니다.

관리자 회원 상세는 `memberApi.ts`에서 `GET /admin/users/{id}/overview`를 호출합니다. 콘텐츠 성과는 `GET /admin/stats/contents`에 기간과 순위 개수를 보내고 응답의 `applied`를 사용합니다. 실제 서버와 Mock이 같은 필터 값과 응답 필드를 사용합니다.

감사 기록 화면은 최고 관리자 세션으로 목록을 수집하고 CSRF를 적용한 `POST /admin/audit-logs/export`의 204 응답을 받은 뒤 브라우저에서 CSV를 생성합니다. 저장 요청이 실패하면 오류를 표시하고 CSV 생성은 중단합니다. 요청 중 버튼의 중복 동작을 막고 수식으로 해석될 수 있는 셀은 텍스트로 내보냅니다. Mock도 권한을 확인하고 내보내기 요청을 감사 목록에 남깁니다.

관리자 시스템 상태 화면은 `apiUsageApi.ts`로 유료 API 호출 횟수와 한도를 조회합니다. `BACKEND_URL`이 설정된 경우 GET 및 PUT 경로는 실제 서버로 연결되며, 서버 조회 오류를 화면에 표시합니다. 한도 편집은 SUPER_ADMIN에게 표시하고 저장 뒤 TanStack Query 캐시를 갱신합니다. Mock도 같은 요청·응답 필드와 권한을 사용합니다. 횟수와 실패 건수는 비용이나 청구 금액과 별개입니다.

## 부록 C. 엔티티 모델 초안

백엔드 DTO가 정해지기 전까지 프론트에서 쓸 **도메인 모델**입니다. 각 타입은 표시된 파일이 소유합니다. Spring Boot 응답이 달라도 mapper에서 맞추므로 이 모델은 프론트 요구사항이 바뀔 때만 수정합니다.

```ts
// shared/api/… , shared/map/types.ts, shared/config/visibility.ts
type Id = string;
type LatLng = { lat: number; lng: number };
type Visibility = 'PUBLIC' | 'FOLLOWERS' | 'PRIVATE';

// entities/user/model.ts
interface User {
  id: Id;
  username: string;               // 아이디 (영문, 중복 불가). 회원 화면에는 이것만 보여 줌
  nickname: string;               // 표시 이름 = 이름 ?? username (서버 계산). 관리자 화면에서만 씀
  name?: string | null;           // 이름 (한글 가능, 중복 가능, 없으면 null). 프로필의 소개 위에만 보여 줌
  profileImageUrl?: string;
  bio?: string;
  followerCount: number;
  followingCount: number;
  isFollowing?: boolean;
  isBlocked?: boolean;            // 내가 이 회원을 차단했는지 (#179). 상대만 나를 차단했으면 프로필이 404
}

// 새 게시물 · 새 컬렉션의 기본 공개 범위 (#482, GET · PUT /me/default-visibility 응답 그대로)
interface DefaultVisibility {
  post: Visibility;
  collection: Visibility;
}

// entities/place/model.ts
type PlaceCategory = 'CAFE' | 'RESTAURANT' | 'PHOTO_SPOT' | 'SHOP' | 'EXHIBITION' | 'STREET' | 'ATTRACTION' | 'ETC';

interface Place {
  id: Id;
  name: string;
  address?: string;
  location: LatLng;
  category: PlaceCategory;
  isCustom: boolean;              // 사용자 지정 좌표 장소
  externalPlaceId?: string;       // 카카오/구글 장소 ID
  businessHours?: BusinessHours;  // 없으면 "확인 필요"
}

type VisitStatus = 'WANT_TO_GO' | 'VISITED';

interface SavedPlace {
  id: Id;
  place: Place;
  collectionIds: Id[];
  visitStatus: VisitStatus;
  memo?: string;
  /** 저장 목록의 서버 제보 자격을 매핑한 값. 응답에서 생략되면 false (#311). */
  canSubmitPlace: boolean;
  /** 이 장소를 원본으로 한 가장 최근 제보의 상태. 생략 · 모르는 값이면 null (#519). */
  submissionStatus: "PENDING" | "APPROVED" | "REJECTED" | null;
  /** 가장 최근 제보가 반려일 때만 그 사유. 아니면 null (#519). */
  submissionRejectReason: string | null;
  /** 내가 올린 사진 1장 (#301). 실제 정의는 entities/place/model.ts */
  photo: { id: Id; url: string; createdAt: string } | null;
  source?: { type: 'POST' | 'COLLECTION' | 'LINK_IMPORT' | 'SEARCH'; refId?: Id; url?: string };
}

// entities/collection/model.ts
interface Collection {
  id: Id;
  owner: User;
  title: string;
  description?: string;
  coverImageUrl?: string;
  visibility: Visibility;
  pinColor?: string;
  pinIcon?: string;
  isListed: boolean;              // 탐색 화면 노출 여부 (#286, 수정은 PUT /collections/{id})
  placeCount: number;
  /** 유료일 때만 화면이 보여 줌. 점수가 없으면 null (실제 정의는 entities/collection/model.ts) */
  ratingAverage: number | null;
  ratingCount: number;
  /** 환불되지 않은 구매 수 */
  salesCount: number;
}

// entities/feed/model.ts
// 사진마다 장소를 하나씩 연결할 수 있습니다 (없을 수도 있음). 같은 장소가 여러 사진에 연결될 수 있습니다.
interface PostPhoto {
  url: string;
  placeId: Id | null;
}

interface Post {
  id: Id;
  author: User;
  photos: PostPhoto[];
  places: Place[];                // 사진에 연결된 장소 (중복 제거, 사진 순서)
  content: string;
  visibility: Visibility;
  isSponsored: boolean;
  likeCount: number;
  commentCount: number;
  isLiked: boolean;
  createdAt: string;
}

// app/(main)/import/_api/ — 이 페이지에서만 사용하므로 entities가 아닌 페이지 옆에 둠
interface ImportCandidate {
  tempId: Id;
  extractedName: string;
  extractedAddress?: string;
  matchedPlace?: Place;
  confidence: number;             // 0~1
  needsReview: boolean;           // 일치도 낮음 → 사용자 확인 필요
  isDuplicate: boolean;           // 이미 저장한 장소
  sourceUrl: string;
}

// entities/plan/model/types.ts
// ※ 일정 단순화 반영: 아래 처음 설계 대신 실제 구현은
//   Plan { id, title, date, region, memo, status: 'PLANNING' | 'UPCOMING' | 'DONE', items: PlanItem[] }
//   PlanItem { id, place, fixedTime: string | null, visited } 입니다 (체류 시간 · 시간표 · 경고 없음).
//   최신 정의는 코드(types.ts)가 기준입니다.
interface Plan {
  id: Id;
  title: string;
  date: string;                   // YYYY-MM-DD
  dayStartTime: string;           // HH:mm, 시간표 계산 시작 시각
  stops: PlanStop[];
  status: 'UPCOMING' | 'DONE';
}

interface PlanStop {
  id: Id;
  place: Place;
  order: number;
  fixedStartTime?: string;        // HH:mm, 예약 확정 시각
  stayMinutes: number;
  isFixed: boolean;               // 예약 확정 → 순서 변경·최적화에서 고정
  visited: boolean;
}

interface TimelineEntry {          // buildTimeline 결과 (저장하지 않고 매번 계산)
  stopId: Id;
  arriveAt: string;               // HH:mm
  departAt: string;
  waitMinutes: number;            // 고정 일정 전 대기
  travelMinutesFromPrev?: number;
  travelIsEstimate: boolean;      // 직선거리 추정치 여부
}

type PlanWarning =
  | { type: 'CLOSED_DAY' }
  | { type: 'OUTSIDE_HOURS' }
  | { type: 'NOT_ENOUGH_TRAVEL_TIME'; neededMinutes: number }
  | { type: 'HOURS_UNKNOWN' };
```

---

## 부록 D. 기본 틀 단계 작업 순서 (제안)

1. Next.js 프로젝트 생성 (`frontend/`), TypeScript strict · ESLint(계층 규칙 포함) · `@/*` 경로 alias · Vitest 설정
2. `globals.css` 디자인 토큰 이름 정의, 폰트
3. `shared/ui` 기본 컴포넌트, `shared/api/http.ts`, `shared/config/env.ts`
4. `mocks/` 서버 + fixtures, `next.config.ts` rewrites
5. `app/` 라우트 생성 (빈 페이지 + `loading`/`not-found`), `(main)` 앱 셸, `proxy.ts` 접근 제어
6. `entities/*` 모델 · DTO · mapper · queries
7. 화면별 정적 UI: 피드 → 게시물 상세/작성 → 지도 → 컬렉션 → 외부 링크 가져오기 → 일정
8. `shared/map` 네이버 지도 연동
9. `entities/plan/model` 순수 함수 + 단위 테스트

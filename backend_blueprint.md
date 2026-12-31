# 찜콩 (Pickong) — Backend Blueprint

ERD와 API 명세서('보류' 제외)를 기준으로 정리한 **백엔드 아키텍처 설계 문서**입니다.
하나의 Spring Boot 프로젝트 안에서 도메인별 패키지를 나누는 **모듈러 모놀리스**이고, 각 모듈 안은 **헥사고날(Ports & Adapters) + 클린 아키텍처(의존성 역전)** 구조입니다.

> 공통 내용(API 계약, 오류 형식, 인증 방식, 식별자 규칙, 용어, 보류 범위)은 [common_blueprint.md](common_blueprint.md)에 있습니다.
> 이 문서는 **설계 검토용**입니다. 패키지와 클래스는 아직 만들지 않았고, 설계를 확정한 뒤 모듈별로 필요한 것만 만듭니다.

**설계 기준:** 5명의 백엔드 개발자가 직접 개발하고 오래 유지보수하기 좋은 구조.
아키텍처 이름에 맞추려고 만드는 인터페이스 · DTO · Mapper는 두지 않습니다. 모든 계층과 파일은 "이것이 없으면 무엇을 바꿀 때 어디까지 영향이 가는가"로 존재 이유를 설명할 수 있어야 합니다.

| 장 | 내용 |
| --- | --- |
| 0 | 전제 (기술 스택 · 원칙) |
| 1 | 최상위 패키지 구조의 문제점과 개선 |
| 2 | 도메인 책임과 테이블 소유권 |
| 3 | API ↔ 도메인 매핑 |
| 4 | 전체 패키지 트리와 모듈 내부 규칙 |
| 5 | 핵심 영역 상세 설계 (Plan · Collection/Payment/Settlement · PlaceImport · Conversation) |
| 6 | 모듈 간 의존 · 이벤트 · 트랜잭션 |
| 7 | ArchUnit 검증 규칙 · 테스트 책임 |
| 8 | ERD / API 불일치와 미결정 사항 |
| 9 | 기능을 추가할 때의 패키지 배치 규칙 |
| 부록 A | 보류 기능을 다시 넣을 때의 위치 |

---

## 0. 전제

### 0.1 기술 스택

| 구분 | 선택 | 비고 |
| --- | --- | --- |
| 언어 | Java 21 | record, sealed interface, switch 패턴 매칭 사용 |
| 프레임워크 | Spring Boot | ⚠️ **버전 확정 필요**: 요청서는 3.4, 현재 `backend/build.gradle`은 4.1.2 (8.7 #1) |
| DB | PostgreSQL 16 + PostGIS | `GEOGRAPHY(Point, 4326)`, GiST 인덱스, 부분 UNIQUE 인덱스 |
| 영속성 | Spring Data JPA (+ Hibernate Spatial) | 화면 조회는 JdbcClient 네이티브 SQL 또는 QueryDSL (팀 결정) |
| 마이그레이션 | Flyway (`spring-boot-starter-flyway`) | `resources/db/migration`. 스키마는 Flyway만 만들고 `ddl-auto: none`. 파일 이름 · 순서 규칙은 아래 '마이그레이션' |
| 보안 | Spring Security 7, OAuth2 Client(카카오 · Google), JWT(Spring Security의 Nimbus 인코더 · 디코더) | 이메일 · 비밀번호 로그인 없음. 보안 설정 상세는 아래 '보안 결정' |
| 실시간 | Spring WebSocket + STOMP (SockJS 없음) | DM · 그룹 채팅. 서버마다 simple broker, 서버 간 전달은 Redis Pub/Sub (5.4) |
| Redis | Redis 7 + Spring Data Redis | 지금은 WebSocket 서버 간 전달(Pub/Sub)만. **선택:** 정하지 않으면 서버 안에서만 전달합니다(5.4.5). 지도 캐시 등 다른 용도는 쓰는 기능이 생길 때 추가 |
| 테스트 | JUnit 5, ArchUnit, Testcontainers(PostGIS 16, Redis 7은 중계 테스트만) | `TestcontainersConfiguration`. Docker가 없으면 DB 테스트는 실패(건너뛰지 않음) |

#### 마이그레이션

- **처음 스키마는 `V1__init_schema.sql`(테이블 · 제약 · 인덱스) + `V2__init_seed_data.sql`(장소 카테고리 · 약관 1.0 · 1.1과 조항)입니다.** 2026-12-03에 V1~V58을 이 둘로 합쳤습니다. 합치기 전 파일과 이 문서에 남은 `V숫자` 언급(예: "V22에서 추가")은 그때의 변경 이력이며 git 기록에서 볼 수 있습니다.
- **두 파일은 고치지 않습니다.** 스키마 · 초기 데이터를 바꿀 때는 새 파일을 추가합니다. 적용된 파일을 고치면 Flyway 체크섬 검사가 실패해 앱이 뜨지 않습니다.
- **새 파일 이름은 `V{yyyyMMddHHmm}__{설명}.sql`**, 버전은 파일을 만든 시각(한국 시간)입니다. 예: `V202612041530__add_place_name_search.sql`. 브랜치끼리 번호가 겹치지 않아 병합 전에 번호를 바꿀 일이 없습니다.
- 늦게 병합된 파일이 이미 적용된 파일보다 앞선 버전일 수 있어 `spring.flyway.out-of-order: true`로 둡니다. 그래서 **한 마이그레이션이 다른 열린 브랜치의 마이그레이션에 기대면 안 됩니다.** 기대야 하면 그 브랜치가 병합된 뒤 파일을 만듭니다.
- **로컬 DB를 처음부터 다시 만들 때:** `docker compose rm -sf db && docker volume rm pickong_db_data`로 DB 볼륨만 지우고 다시 띄우면 Flyway가 V1부터 적용합니다. 합치기 전에 만든 로컬 DB는 체크섬이 달라 한 번 다시 만들어야 합니다.
- 마이그레이션 테스트(`src/test/java/com/pickong/migration`)는 최종 스키마의 제약을 검사합니다. 특정 버전까지만 올리는(`target`) 테스트는 버전이 시각이라 쓰지 않습니다.

패키지 구조는 Spring Boot 3.4와 4.x 어느 쪽이어도 똑같이 적용됩니다.

### 0.2 원칙 요약

1. **모듈은 비즈니스 책임과 데이터 소유권으로 나눕니다.** URL 접두사(`/admin`, `/me`)로 나누지 않습니다.
2. **테이블마다 소유 모듈은 하나입니다.** 다른 모듈은 그 테이블에 쓰지 않습니다.
3. **domain은 순수 Java입니다.** Spring · JPA · HTTP · 외부 API를 모릅니다.
4. **의존은 바깥(adapter) → 안쪽(application → domain)** 방향으로만 흐르고, application은 출력 포트(인터페이스)로 DB와 외부 시스템을 씁니다.
5. **모듈 간 의존은 비순환 그래프이며, 허용 목록을 ArchUnit 테스트에 둡니다.**
6. **필요한 패키지만 만듭니다.** 규칙이 없는 기능에는 도메인 모델 · Mapper · 정책 클래스를 만들지 않습니다.

---

## 1. 최상위 패키지 구조의 문제점과 개선

### 1.1 현재 상태

현재 `backend/src/main/java/com/pickong/`에는 `PickongApplication.java`만 있고, 패키지는 이 문서의 이전 버전에서 **설계만** 했습니다.
이전 설계의 최상위 모듈 19개(`auth`, `user`, `social`, `terms`, `media`, `place`, `route`, `savedplace`, `feed`, `collection`, `plan`, `placeimport`, `conversation`, `notification`, `moderation`, `creator`, `settlement`, `payment`, `admin`)와 `common`은 **그대로 유지합니다.**
각 모듈이 소유 테이블과 API를 겹치지 않게 나누고 있고(2장), 의존 그래프에 순환이 없습니다(6.2).

### 1.2 유지하는 결정과 근거

| 결정 | 근거 |
| --- | --- |
| `place`(공용 장소)와 `savedplace`(개인 저장)를 분리 | `places`는 모든 사용자가 공유하는 마스터 데이터이고, `saved_places`는 회원 개인 데이터입니다. 바뀌는 이유와 권한 규칙이 다릅니다 |
| `settlement`를 `creator`에서 분리 | 정산은 구매(`collection`)를 읽고, `collection`은 판매 자격·수수료율 때문에 `creator`를 읽습니다. 정산이 `creator` 안에 있으면 `creator ↔ collection` 순환이 생깁니다 |
| `payment`는 결제·환불 기록만 | PG 연동과 결제 상태는 컬렉션과 무관하게 재사용됩니다 (Plus 구독 등) |
| `terms`를 `user`에서 분리 | 약관은 버전 · 시행일 · 필수 여부라는 독자적인 생명주기가 있고, 가입 전(비회원)에도 조회됩니다 |
| `notification`은 최상위(leaf) 모듈 | 여러 모듈의 이벤트를 받기만 하고, 어떤 모듈도 `notification`에 의존하지 않습니다 |
| 패키지 이름 `placeimport` | `import`는 Java 예약어라 패키지 이름으로 쓸 수 없습니다 |

### 1.3 바꾸는 것

| # | 이전 설계 | 문제 | 개선 |
| --- | --- | --- | --- |
| 1 | `admin` 모듈이 관리자 API를 모두 받고 각 모듈 in-port를 호출 (파사드) | `admin`이 5개 모듈에 의존하고, 크리에이터 승인 규칙을 고치려면 `creator`와 `admin` 두 곳을 열어야 합니다. 파사드 서비스는 위임만 하는 형식적인 계층입니다 | **관리자 API 컨트롤러는 담당 모듈의 `adapter/in/web/admin/`에 둡니다.** `admin`은 관리자 계정 · 인증 · 역할 · 작업 기록만 담당하고, 다른 모듈이 `admin`의 작업 기록 포트를 호출합니다 (의존 방향이 뒤집힘) |
| 2 | `route` 모듈 안에 방문 순서 최적화 알고리즘 | 최적화 규칙은 고정 시간 · 예약 · 체류 시간 같은 **일정 규칙**에 따라 바뀝니다. 길찾기 모듈에 있으면 일정 규칙을 바꿀 때 `route`를 고쳐야 합니다 | **최적화 · 충돌 검증은 `plan/domain/policy`**, `route`는 **외부 길찾기 호출 · 이동 시간 행렬 · 캐시**만 담당 (5.1) |
| 3 | 모듈 내부 `port/in/command`, `port/in/result` | 요청서의 표준 구조와 다르고, 입력·출력 모델이 포트 폴더 안에 섞여 있습니다 | `application/dto`로 통일 (Command · Query · Result) |
| 4 | 모든 테이블에 domain 모델 + JPA 엔티티 + Mapper | 팔로우, 좋아요, 작업 로그처럼 규칙이 없는 테이블까지 3중 구조가 되어 파일만 늘어납니다 | **3단계 기준**으로 분리 여부를 정합니다 (4.2) |
| 5 | 모듈 내부 템플릿에 이벤트 리스너 · 스케줄러 위치가 없음 | 리스너와 스케줄러가 service에 섞이기 쉽습니다 | `adapter/in/event`, `adapter/in/scheduler` 추가. 둘 다 HTTP와 같은 "입력"이므로 in-port만 호출 |
| 6 | 외부 API 어댑터 위치가 `adapter/out/kakao`, `out/pg` 등으로 제각각 | 무엇이 외부 연동인지 한눈에 보이지 않습니다 | `adapter/out/external/<대상>/`으로 통일 |
| 7 | `common/domain`의 범위가 정해지지 않음 | 공통 패키지로 비즈니스 규칙이 모이기 쉽습니다 | **공유 커널을 목록으로 고정**하고, 추가할 때는 팀 전체 리뷰 (4.5) |

### 1.4 새로 만들지 않는 것

| 후보 | 만들지 않는 이유 |
| --- | --- |
| `tag` 모듈 | 태그 API가 전부 보류입니다. 보류를 풀면 별도 모듈로 만듭니다 (부록 A) |
| `comment`, `like` 모듈 | 댓글·좋아요는 게시물의 공개 범위·카운터·삭제와 함께 움직입니다 (2.2). `feed` 모듈 안에 둡니다 |
| `purchase` 모듈 | 구매는 컬렉션 버전·잠금·미리보기 규칙과 떼어 낼 수 없습니다. 분리하면 `collection ↔ purchase` 순환이 생깁니다 (2.2) |
| `shared/` 비즈니스 패키지 | 여러 모듈이 같은 규칙을 쓰면, 그 규칙을 소유한 모듈의 공개 포트로 제공합니다 |

---

## 2. 도메인 책임과 테이블 소유권

### 2.1 모듈별 책임 · 소유 테이블

**소유 = 그 테이블에 쓰기(INSERT·UPDATE·DELETE)를 하고 JPA 엔티티를 가지는 유일한 모듈**입니다.

| 모듈 | 책임 | 소유 테이블 | 하지 않는 것 |
| --- | --- | --- | --- |
| `auth` | 회원 인증, 토큰 발급·로테이션, 소셜 계정 연결, 비밀번호 재설정, Spring Security 설정, WebSocket 인증 | `refresh_tokens`, `user_social_accounts` | 회원 정보 저장 (`users`는 `user` 소유) |
| `user` | 회원 · 프로필 · 상태(정지·탈퇴), 탈퇴 사유, 사용자 설정, 카운터 | `users`, `withdrawal_reasons`, `user_settings`, `user_interests` | 제재 사유·이력 (`moderation`), 팔로우 (`social`) |
| `social` | 팔로우 · 차단, 관계 판정(팔로워인가, 차단했는가) | `follows`, `user_blocks` | 팔로워 수 저장 (`users.follower_count`는 `user`가 갱신) |
| `terms` | 약관 버전 · 현재 약관 판정 · 약관 본문 · 동의 · 철회 | `terms`, `terms_sections`, `user_terms_agreements` | |
| `media` | 업로드 URL 발급 · 업로드 확인 · 이미지 처리 · 재시도 · 정리 | `media_files`, `media_upload_issues` | 어떤 게시물의 사진인지 (`feed_photos`가 참조) |
| `place` | 장소 마스터, 외부 장소 참조, 영업시간, 장소 이름 검색(링크 가져오기 매칭 · 지도 장소 검색), 본인 장소 기반 제보, 회원별 지도 핀 색 · 카테고리 칩 설정 | `places`, `place_submissions`, `place_external_refs`, `place_business_hours`, `place_hours_exceptions`, `place_categories`, `user_category_pin_colors`, `user_saved_pin_colors`, `user_map_category_settings` | 개인 메모·방문 상태 (`savedplace`). 제보 승인으로 `saved_places`를 만들지 않음 |
| `route` | 외부 길찾기 호출, 이동 시간 · 거리 · 행렬, 캐시 | 없음 | 방문 순서 최적화 (`plan`) |
| `savedplace` | 저장 장소(찜), 방문 상태, 메모, 저장 출처, 개인 사진 | `saved_places`, `saved_place_photos` (V48, 8.1 #4) | 컬렉션 구성 (`collection`) |
| `feed` | 게시물 · 사진 · 장소 태그, 댓글, 좋아요, 북마크, 피드 | `feeds`, `feed_photos`, `feed_places`, `feed_likes`, `feed_bookmarks`, `comments`, `comment_likes` | |
| `collection` | 컬렉션 · 구성 장소, 유료 가격, 버전 스냅샷, 구매 권한, 열람 기록, 별점, 환불 가능 판정, 정산 대상 판정 | `collections`, `collection_places`, `collection_versions`, `collection_version_places`, `collection_purchases`, `collection_ratings` | PG 호출, 결제·환불 기록 (`payment`) |
| `plan` | 일정 · 일정 장소 · 예약, 방문 처리, **방문 순서 최적화 · 일정 충돌 검증**, 동선 추천 회원별 하루 제한, 날씨 | `plans`, `plan_items`, `plan_item_reservations`, `plan_route_walking_uses`, `plan_route_legs` | 외부 길찾기 호출 (`route`) |
| `placeimport` | 링크 수집 → 본문 분석 → LLM 추출 → 장소 검증 작업, 진행 상태, 비용 기록 | `import_jobs`, `import_extraction_runs` | 장소 저장 (`savedplace` 일괄 저장 API) |
| `conversation` | 1:1 · 그룹 대화방, 참여자, 메시지, 읽음, 실시간 전달 | `conversations`, `conversation_members`, `messages` | |
| `notification` | 앱 안 알림 생성 · 조회 · 읽음, 푸시 기기 등록 · 발송(#383) | `notifications`, `user_devices` | 무엇을 알릴지 결정하는 업무 규칙 (각 모듈의 이벤트) |
| `moderation` | 신고 접수·처리, 회원 제재·해제 | `reports`, `user_sanctions` | 회원 상태 저장 (`user`가 `users.status` 갱신) |
| `creator` | 신청·심사·자격, 정산 계좌, 승인 시 기본 등급, 관리자 등급·수수료 운영 구현. 자격 박탈 API는 후속 | `creator_applications`, `creators`, `creator_grades`, `creator_status_histories`, `payout_accounts` | 정산 마감 (`settlement`) |
| `settlement` | 월 정산 마감 · 관리자 및 회원 조회 · 보류·이력 | `creator_settlements`, `settlement_cancellation_adjustments`, `settlement_events`, `settlement_auto_runs` | 구매 판정·매출(`collection`), 계좌·자격(`creator`), 인가·감사(`admin`) |
| `payment` | 결제 준비 · 승인 · 실패, PG 연동, 환불 실행 · 기록, 결제 대사 | `payments`, `refunds` | 구매 권한 부여, 환불 가능 판정 (`collection`) |
| `analytics` | 방문 기록 수집, 관리자 통계 (#428) | `daily_visits` | 다른 모듈 데이터 변경 (개수만 읽음) |
| `monitoring` | 서버 상태 확인, 장애 알림, 배포 정보와 최근 요청, 정기 작업 실행 기록, 유료 API 월 한도 및 호출 집계, Refresh Token 재사용 일별 집계(#540) | `api_usage_policies`, `api_usage_months`, `api_usage_days`, `api_usage_alerts`, `refresh_reuse_days` | 서버가 멈춘 것의 감지 (외부 감시) |
| `admin` | 관리자 계정 · 로그인 · 역할(최고 관리자 · 관리자 · 스태프)과 계정 관리, 접속 기록 · IP 차단, 관리자 필터 체인, 관리자 작업 기록 | `admins`, `admin_action_logs`, `admin_access_logs`, `admin_ip_blocks` | 신고 처리 · 승인 · 정산 확정 같은 업무 규칙 (담당 모듈) |

### 2.2 경계 결정

| 질문 | 결정 | 근거 |
| --- | --- | --- |
| Comment · Like · Bookmark를 `feed` 안에 둘까 | **`feed` 안에 둡니다.** 단, 게시물 애그리거트와 **별도 애그리거트**(Comment, 좋아요·북마크는 관계 테이블)로 다룹니다 | 셋 다 게시물의 공개 범위 · 차단 · 삭제 규칙을 그대로 따르고, 카운터(`like_count`, `comment_count`, `bookmark_count`)가 `feeds`에 있습니다. 분리하면 게시물 볼 권한 판정을 다른 모듈에 공개해야 합니다. 애그리거트를 나누는 이유는 댓글 하나 쓸 때 게시물 전체를 잠그지 않기 위해서입니다 |
| Purchase · CollectionVersion을 `collection` 안에 둘까 | **`collection` 안에 둡니다** | 잠금·미리보기 판정에는 구매 여부가 필요하고, 구매에는 가격·버전이 필요합니다. 나누면 서로 의존하는 순환이 생깁니다. "구매한 사람만 전체를 본다"는 규칙 하나가 한 모듈에 있어야 고치기 쉽습니다 |
| Refund를 `payment`에서 관리할까 | **기록과 PG 취소는 `payment`, 환불 가능 여부 판정은 `collection`** | `refunds`는 결제(`payment_id`)의 취소 기록이고 PG 호출과 함께 움직입니다. 반면 "첫 열람 전 · 기한 내 · 정산 전"은 컬렉션 구매 규칙입니다. 다른 결제 목적이 생기면 환불 조건도 목적마다 다릅니다 |
| 팔로우 · 차단을 `social`에 둘까 | **`social`에 둡니다** | 차단하면 팔로우를 함께 끊어야 하므로 한 트랜잭션·한 모듈이 맞습니다. 게시물·DM·검색이 모두 "관계 판정"을 쓰므로 하위 모듈로 둡니다 |
| 사용자 설정을 `user`에 둘까 | **`user`에 둡니다** | 회원 1명에게 속한 개인 설정이고, 다른 데이터와 규칙을 공유하지 않습니다. 별도 모듈로 만들 만큼 규칙이 없습니다 |
| 지도 카테고리 칩 설정을 어디에 둘까 | **`place`에 둡니다** (#294, 처음엔 `user`) | 숨긴 카테고리까지 행으로 남기고 모르는 코드를 막으려면 카테고리 목록(`place_categories`)이 필요한데, `user`는 `place`에 의존할 수 없습니다(6.2). 회원 × 카테고리 설정인 핀 색과 같은 자리이고, 탈퇴 정리도 같은 방식(`UserWithdrawnEvent`)입니다 |
| Tag를 별도 도메인으로 둘까 | **지금은 만들지 않고, 보류를 풀면 별도 `tag` 모듈** | 태그는 게시물 · 장소 · 사용자 통계 세 곳에 걸쳐 있어 어느 한 모듈에 넣으면 그 모듈이 다른 모듈 데이터를 집계하게 됩니다 |
| 관리자 API | **업무 규칙과 컨트롤러는 담당 모듈, `admin`은 인증 · 역할 · 작업 기록** | 1.3 #1 |
| `/me/**` API | 경로가 아니라 **반환 데이터의 소유자**로 배정 | `/me/purchases` → `collection`, `/me/payments` → `payment`, `/me/creator/settlements` → `settlement`, `/me/bookmarked-feeds` → `feed` |
| `/users/{username}/**` API | 마찬가지로 반환 데이터 기준 | `/feeds` → `feed`, `/collections` → `collection`, `/plans` → `plan`, `/saved-places` → `savedplace` |
| `GET /auth/username-availability` | **`user`** | `users.username`의 규칙과 UNIQUE는 `user`가 소유합니다 (`UsernameController`) |

### 2.3 다른 모듈의 요청으로 바뀌는 컬럼

소유 모듈이 아닌 곳에서 값을 바꿔야 하는 컬럼은 **소유 모듈의 공개 포트를 통해서만** 바꿉니다.

| 컬럼 | 소유 | 바꾸게 하는 모듈 | 방법 |
| --- | --- | --- | --- |
| `users.follower_count`, `following_count` | user | social | `UserCounterUseCase` (같은 트랜잭션, 원자적 증감) |
| `users.feed_count` | user | feed | `UserCounterUseCase` |
| `users.status`, `suspended_until` | user | moderation | `UserStatusUseCase.suspend / ban / lift` |
| `users.password_hash`, `last_login_at` | user | auth | `UserAccountUseCase` |
| `saved_places.visit_status`, `visited_at` | savedplace | plan (방문 기록) | `SavedPlaceCommandUseCase.markVisited` |
| `collection_places` 행 삭제, `collections.place_count` | collection | savedplace (저장 장소 삭제) | 동기 이벤트 `SavedPlaceDeletingEvent` (6.3) |
| `notifications`의 일정 알림(`PLAN_REMINDER`) 행 삭제 | notification | plan (날짜 바꾸기, #495) | 동기 이벤트 `PlanDateChangedEvent` → `NotificationUseCase.forgetPlanReminder` (6.4) |
| `collection_purchases` 생성 · `status` | collection | payment (승인·환불 완료) | `PaymentPurposeHandler` SPI (5.2) |
| `collection_purchases.settlement_id` | collection | settlement | `PurchaseSettlementUseCase.linkSettlement` |
| `admin_action_logs` | admin | moderation, creator, settlement | `AdminActionLogUseCase.record` (같은 트랜잭션) |

### 2.4 보류 기능의 테이블

`tags`, `feed_tags`, `place_tags`, `user_tag_stats`는 **지금 어떤 모듈도 소유하지 않습니다.** (`user_devices`는 #383에서 보류를 풀어 notification이 소유합니다, V58) Flyway 초기 스크립트에 넣을지는 8.7에서 정합니다. 보류를 풀 때의 위치는 부록 A에 있습니다.

---

## 3. API ↔ 도메인 매핑

> 경로의 `/api/v1`은 생략했습니다. **보류 API는 빠져 있습니다.**
> "입력 포트"는 컨트롤러가 호출하는 in-port와 메서드입니다. 이름 규칙은 4.3.

### auth
| 메서드 | 경로 | 입력 포트 · 메서드 | 비고 |
| --- | --- | --- | --- |
| GET | `/auth/signup` | `SignUpUseCase.getSession` | 임시 가입 쿠키의 소셜 계정 정보 (온보딩 기본값) |
| POST | `/auth/signup` | `SignUpUseCase.signUp` + `TokenUseCase.issue` | 회원 생성(user) → 소셜 계정 연결 → 약관 동의(terms), 한 트랜잭션 → 세션 쿠키 |
| DELETE | `/auth/signup` | 컨트롤러만 (가입 쿠키 삭제) | 서버에 남는 것 없음 |
| GET | `/auth/oauth2/authorization/{kakao\|google}` → 콜백 `/auth/oauth2/callback/{provider}` | Spring Security → `OAuth2LoginSuccessHandler` → `LoginUseCase.loginWithSocial` + `TokenUseCase.issue` | 컨트롤러 없음 |
| POST | `/auth/refresh` | `TokenUseCase.refresh` | 로테이션 · 재사용 감지 |
| POST | `/auth/logout` | `TokenUseCase.logout` | |
| POST | `/auth/logout-all` | `TokenUseCase.revokeAllSessions` | 모든 기기에서 로그아웃(#554). 로그인 필요(`/auth/**` 공개보다 먼저 `authenticated()`), 쿠키 삭제, 204 |
| GET | `/me/social-accounts` | `SocialAccountUseCase.list` | 연결 순서대로, 가입 수단은 `canUnlink=false` |
| POST | `/me/social-accounts/{kakao\|google}` | `SocialAccountUseCase.startLink` | 연결 토큰(5분)이 붙은 시작 주소 `{authorizationUrl}` |
| (콜백) | `/auth/oauth2/authorization/{provider}?link=` → 콜백 | `LinkAwareAuthorizationRequestResolver` → `OAuth2LoginSuccessHandler` → `SocialAccountUseCase.link` | 결과는 `/settings/login-methods?linked=` · `?error=` |
| DELETE | `/me/social-accounts/{kakao\|google}` | `SocialAccountUseCase.unlink` | 찜콩에서만 해제, 가입 수단은 409 |
| POST | `/me/withdrawal` | `AccountWithdrawalUseCase.requestWithdrawal`(→ user `UserWithdrawalUseCase`) + `TokenUseCase.revokeAllSessions` | 탈퇴 신청. 모든 기기 세션 폐기, 쿠키 삭제, 204 |
| GET | `/auth/withdrawal` | `AccountWithdrawalUseCase.getRestoreSession` | 탈퇴 취소 쿠키의 탈퇴 상태 `{username, requestedAt, anonymizeAt}` |
| POST | `/auth/withdrawal/cancel` | `AccountWithdrawalUseCase.cancelWithdrawal` + `TokenUseCase.issue` | 탈퇴 취소 → ACTIVE, 세션 발급 |
| DELETE | `/auth/withdrawal` | 컨트롤러만 (탈퇴 취소 쿠키 삭제) | 탈퇴는 그대로 |
| WS | `/ws` 핸드셰이크 (실제 주소 `/api/v1/ws`) | 보안 필터 체인 + `auth/adapter/in/websocket` 인증 인터셉터 | 5.4 |

> **소셜 로그인 스키마 결정 (V1)**
> - 로그인 수단은 카카오 · Google만. `user_social_accounts`의 `(provider, provider_id)` UNIQUE(같은 소셜 계정은 한 찜콩 계정에만), `(user_id, provider)` UNIQUE(제공자마다 하나만 연결).
> - 이메일 1인 1계정: 제공자가 준 **인증된** 이메일만 저장합니다 (가입 계정 → `users.email`, 연결 계정마다 → `user_social_accounts.email`, ERD에 컬럼 추가). 가입 · 연결하려는 소셜 계정의 이메일이 다른 회원의 이메일과 겹치면 "이미 가입된 이메일"로 막고 자동 연결은 하지 않습니다. `users.email`은 대소문자 무시 UNIQUE로 DB가 보장하고, 연결 계정 이메일은 같은 회원의 카카오 · Google 이메일이 같을 수 있어 서비스에서 확인합니다. 카카오는 이메일을 주지 않을 수 있어 확실한 1인 1계정은 이후 휴대폰 본인확인으로 보장합니다.
> - 아이디(`username`)는 대소문자 무시 UNIQUE, 이름(`display_name`)은 NULL 허용. 회원 행은 온보딩을 마칠 때 만들어지므로 온보딩 완료 여부 컬럼은 두지 않습니다.

> **보안 결정 (2단계)**
> - **Access Token:** JWT · HS256 · 15분, 쿠키 `pickong_at`. 내용은 `iss=pickong`, `sub=회원 id`, `iat`, `exp`만 (개인정보 없음). 비밀값은 환경변수 `JWT_SECRET` 또는 `backend/.env`, 기본값 없음(없으면 시작 실패).
>   - 백엔드와 **별개인 서버**(예: 분리된 WebSocket 서버, 다른 서비스)가 토큰을 직접 검증하게 되면 비밀값을 나눠 주지 않도록 **RS256(공개키 검증)으로 바꿉니다.** Refresh Token은 DB에 있는 별개 값이라 바꿔도 사용자는 로그아웃되지 않습니다.
> - **인증 필터:** `JwtCookieAuthenticationFilter`가 쿠키 서명·만료와 `UserAccountUseCase.canLogin`의 현재 ACTIVE 상태를 검사하고, 실패하면 비로그인으로 통과시킵니다. 로그인이 필요한 경로는 인가 단계가 401로 막고, 공개 경로(재발급 등)는 만료된 쿠키가 있어도 동작해야 하기 때문입니다. (Resource Server 필터는 잘못된 토큰이면 공개 경로에서도 401을 내서 쓰지 않음)
> - **세션 없음(STATELESS)**, 폼 로그인 · Basic · 기본 로그아웃 끔. 401 · 403은 공통 오류 형식 JSON.
> - **CSRF:** 쿠키 SameSite=Lax + Spring CSRF 토큰(SPA 방식: `XSRF-TOKEN` 쿠키 → `X-XSRF-TOKEN` 헤더). 토큰 오류는 403 `INVALID_CSRF_TOKEN`으로 권한 오류와 구분합니다. GET으로 상태를 바꾸지 않습니다.
> - **신뢰 프록시 (#449):** 호스트 HTTPS 프록시가 외부 `X-Forwarded-For`와 `X-Forwarded-Proto`를 검증된 클라이언트 IP와 실제 스킴으로 덮어씁니다. 별도 앞단 프록시가 있으면 검증된 앞단에서 온 주소만 사용합니다. 컨테이너 nginx는 이 두 값을 REST는 Next, WebSocket은 백엔드로 전달합니다. Tomcat은 전용 네트워크의 nginx·Next 고정 주소 두 개만 신뢰하며 forwarded host·port 재매핑은 끕니다. 백엔드 포트는 호스트에 게시하지 않습니다.
> - **운영 활성화:** 호스트 프록시와 앞단 여부, Docker 대역 충돌 여부를 확인한 뒤 운영 Compose의 `SERVER_FORWARD_HEADERS_STRATEGY`를 `NATIVE`로 설정합니다. 기본값 `NONE`에서는 관리자 IP에 직접 연결한 피어 주소가 사용됩니다. 호스트 경계를 확인하기 전에는 이 변경의 운영 릴리스를 보류합니다. 활성화된 HTTPS 요청은 관리자 IP 판정에 Tomcat이 확정한 주소를 사용하고 `XSRF-TOKEN`에 `Secure`가 붙습니다. 로컬 `http://localhost`에서는 전달 헤더 처리를 켜지 않으며 로그인과 CSRF 검사를 그대로 적용합니다.
> - **경로 기준:** DispatcherServlet이 `/api/v1`이라 Spring Boot가 보안 경로 패턴의 basePath를 `/api/v1`로 잡습니다. 보안 설정의 경로는 `/api/v1`을 빼고 적습니다.
> - **`@CurrentUser LoginUser`**(common/security) + `CurrentUserArgumentResolver`(common/web). `required = false`면 비로그인 시 null.

> **Refresh Token 결정 (3단계)**
> - 랜덤 256비트 문자열(JWT 아님), DB에는 SHA-256 해시만. 수명 7일, 재발급할 때마다 '지금 + 7일'로 연장(슬라이딩).
> - **세션 최대 수명(#553):** family 시작 시각(`refresh_tokens.family_started_at`, 첫 로그인 때 정하고 로테이션 때 이어받음)부터 `absolute-ttl`(30일)이 지나면 재발급을 401 `INVALID_REFRESH_TOKEN`으로 거절하고 쿠키를 지웁니다(세션은 따로 폐기하지 않음). 새 토큰의 만료는 `min(지금 + 7일, 시작 + 30일)`이고 쿠키 Max-Age도 같은 남은 수명(`IssuedTokens.refreshMaxAge`)입니다. 유예 재시도(`retryRotation`)도 같은 상한을 따르며, 유예를 넘긴 재사용 감지는 상한 확인보다 먼저입니다. 피해자가 7일 넘게 접속하지 않아 재사용 감지가 일어나지 않아도, 탈취된 세션은 길어야 30일에 끝납니다. 시작 시각을 따로 둔 이유: 만료 후 7일이 지난 행은 정리 작업이 지워 `MIN(created_at)`으로는 알 수 없습니다.
> - **로테이션 · 재사용 감지:** 재발급하면 쓴 토큰을 폐기(`revoked_at`)하고 같은 family로 새 토큰 발급. 폐기된 토큰이 다시 오면 family 전체 폐기. 폐기는 조건부 UPDATE(`WHERE revoked_at IS NULL`)라 같은 토큰을 두 요청이 함께 폐기할 수 없습니다. 별도 '로테이션됨' 컬럼 없이 `revoked_at` 하나로 판단합니다.
> - **재시도 유예(#515):** 폐기된 지 `reuse-grace`(30초)가 안 지난 토큰이 다시 오고 그 family에 살아 있는 토큰이 있으면, 재발급 응답(Set-Cookie)을 못 받은 클라이언트의 재시도로 봅니다(모바일 앱 전환 · 새로고침 · 네트워크 전환). 살아 있는 토큰을 폐기하고 새 토큰을 발급하며 세션은 유지됩니다. 같은 토큰으로 동시에 온 두 번째 요청도 같은 방식으로 처리합니다. 유예가 지났거나 family에 살아 있는 토큰이 없으면(로그아웃 · 재사용 감지 · 제재) 지금처럼 family 전체를 폐기합니다. 정지 · 탈퇴 회원은 유예 안이어도 `ACCOUNT_UNAVAILABLE`. 살아 있는 토큰은 사용자 행을 잠근 뒤 다시 읽어, 재시도가 동시에 와도 세션이 끝나지 않습니다.
> - **재발급 로그 · 집계:** 재사용 감지로 세션을 폐기하면 WARN, 유예로 재발급하면 INFO를 남깁니다(원인, 회원 id, family, 폐기 후 경과 초). 토큰 원문 · 해시는 남기지 않습니다. 같은 때 `RefreshTokenReuseObservedEvent`(결과 · 원인 · 경과 초)를 발행해 monitoring이 일별로 셉니다(#540, 운영 상태 화면). 원인: 유예 초과 재사용 `GRACE_EXPIRED`, 유예 안이지만 살아 있는 토큰 없음 `SESSION_ENDED`, 잠그는 사이 다른 재시도가 먼저 바꿈 `CONCURRENT`(유예 재발급은 `WITHIN_GRACE` · `CONCURRENT`).
> - 세션 폐기 후 401을 던질 때 폐기가 롤백되지 않도록 `refresh`는 `@Transactional(noRollbackFor = BusinessException.class)`.
> - **동시 재발급:** 같은 브라우저는 재발급을 한 번에 하나만 보냅니다. 탭 안에서는 진행 중인 재발급 하나를 함께 기다리고, 여러 탭 사이는 Web Locks로 줄을 세웁니다. 잠금은 응답(Set-Cookie)을 받은 뒤 풀리므로 다음 탭은 새 토큰으로 요청합니다. 서버의 동시 처리(위 재시도 유예)는 그래도 겹쳤을 때(Web Locks 미지원 브라우저, 재발급 중 탭을 닫아 잠금이 먼저 풀린 경우)의 대비입니다. 이때 두 응답이 거꾸로 도착하면 브라우저에 먼저 폐기된 토큰이 남아, 다음 재발급이 유예 시간 안에 오지 않으면 세션이 끝납니다. 두 토큰을 모두 살려 두면 막을 수 있지만, 쓰이지 않는 토큰이 7일 동안 남고 재사용 감지가 약해져 택하지 않았습니다.
> - **발급·재발급 시 회원 상태 확인:** `UserAccountUseCase.canLoginForUpdate`로 사용자 행을 먼저 잠그고 만료 정지를 정리합니다. ACTIVE가 아니면 발급을 거절하며 재발급 시 남은 모든 기기의 토큰을 폐기하고 401을 반환합니다.
> - **로그아웃:** `POST /auth/logout`은 이 기기(family)만 폐기. `POST /auth/logout-all`(#554)은 이 회원의 살아 있는 Refresh Token을 모두 폐기합니다(탈퇴 · 정지와 같은 `revokeAllSessions`). Access Token은 서버에 저장하지 않는 서명 토큰이라 다른 기기는 만료(최대 15분)까지 남습니다.
> - **쿠키:** `pickong_at`(Path=/, Max-Age 15분), `pickong_rt`(Path=/api/v1/auth, Max-Age 7일, 세션 최대 수명이 가까우면 그때까지), 모두 HttpOnly · SameSite=Lax. Secure(`COOKIE_SECURE`, 기본 true) · Domain(`COOKIE_DOMAIN`, 기본 비움)은 설정값.
> - **로그인 상태 표시 쿠키(#332):** `TokenCookieWriter`가 토큰을 쓸 때 `pickong_session`(Path=/, Max-Age는 Refresh와 같음(보통 7일), SameSite=Lax, **HttpOnly 아님**)도 씁니다. 값은 새 Access Token의 만료 시각(epoch 초)이고, 토큰을 지울 때(재발급 실패 · 로그아웃 · 탈퇴 등) 함께 지웁니다. 만료된 `pickong_at`은 브라우저가 지워 공개 경로가 비로그인 결과(404)를 주므로, 프론트가 이 값으로 요청 전에 미리 재발급합니다. 인증 판단에는 쓰지 않으며 토큰 값도 담지 않습니다.
> - **만료 토큰 정리:** `auth/adapter/in/scheduler/ExpiredTokenCleanupScheduler`가 매일 04:00(한국 시간)에 `TokenUseCase.deleteExpiredTokens`를 호출해, 만료된 지 7일(`cleanup-retention`)이 지난 행을 폐기 여부와 관계없이 지웁니다. 만료 전의 폐기된 토큰은 남기므로 재사용 감지는 만료까지 동작합니다. 같은 결과가 나오는 작업이라 분산 잠금은 쓰지 않습니다. `@EnableScheduling`은 `common/config/SchedulingConfig`.

> **소셜 로그인 결정 (4단계)**
> - Spring Security OAuth2 Client(`spring-boot-starter-security-oauth2-client`). 카카오는 provider 주소를 직접 등록, Google은 기본 등록(OIDC, `openid` scope로 ID 토큰 · nonce 검증).
> - 경로: 시작 `/api/v1/auth/oauth2/authorization/{provider}`, 콜백 `/api/v1/auth/oauth2/callback/{provider}`. **OAuth2 필터 matcher에는 Boot basePath가 붙지 않아 전체 경로로 설정**(실제 서버 TRACE 로그로 확인).
> - Redirect URI는 `FRONTEND_BASE_URL` 기준(프론트 도메인으로 받아 Next가 전달 → 쿠키가 프론트 도메인에 저장). Spring 7은 콜백 URL과 등록 주소의 일치가 아니라 state만 비교하므로 백엔드가 Next 뒤에 있어도 동작.
> - **OAuth state:** 세션 대신 서명된 쿠키(`pickong_oauth`, 10분, `SignedCookieAuthorizationRequestRepository`). 콜백의 state와 쿠키의 state가 같을 때만 진행, 한 번 쓰면 삭제.
> - **서명 토큰 종류 구분:** Access · 임시 가입 · OAuth state를 모두 같은 키(HS256)로 서명하므로 `token_type` 클레임으로 구분하고(`JwtCodec`), 읽을 때 기대한 종류가 아니면 거절. (임시 가입 토큰의 sub는 카카오 회원번호라, 구분하지 않으면 Access Token으로 통과할 수 있음)
> - **판단(`LoginService`)과 세션 발급(`TokenService`)을 분리**하고 OAuth2 성공 처리(`OAuth2LoginSuccessHandler`)가 이어 붙임. 서비스끼리 호출하지 않는 규칙(4.3) 때문.
> - 임시 가입 세션: 서명된 쿠키 토큰(`pickong_signup`, 30분, Path=/api/v1/auth). 회원 행은 온보딩 완료(5단계) 때 생성.
> - 이메일: 제공자가 인증한 것만(카카오 `is_email_valid` · `is_email_verified`, Google `email_verified`), 소문자로 저장 · 비교. 신규 소셜 계정의 이메일이 이미 연결된 소셜 계정 이메일과 같으면 가입 차단(자동 연결 안 함).
> - 제공자의 Access Token은 저장하지 않음(`NoOpAuthorizedClientRepository`). 프로필 사진은 제공자 URL을 https로 바꿔 그대로 사용(업로드 기능 생기면 복사 검토).

> **온보딩 결정 (5단계)**
> - 이메일 · 비밀번호 로그인과 비밀번호 재설정은 소셜 로그인 전환으로 없앴습니다(위 표에서 제거). `password_reset_tokens` 엔티티는 남아 있지만 V1에 테이블이 없습니다.
> - 가입 흐름은 `auth.SignUpService`가 맡고, 회원 생성은 `user`의 `UserAccountUseCase.register`, 약관 동의는 `terms`의 `TermsUseCase.agreeOnSignup`으로 처리합니다. 회원 생성 · 소셜 계정 연결 · 약관 동의가 **한 트랜잭션**이라 하나라도 실패하면 아무것도 남지 않습니다. 세션 발급은 커밋 뒤 컨트롤러가 `TokenUseCase.issue`로.
> - **아이디 규칙은 `user.domain.vo.Username`**: 영문으로 시작 3~20자, 영문 소문자 · 숫자 · `_` · `.`, 끝 · 연속 마침표 금지, 소문자로 저장. 예약어(admin · pickong · official 등)는 '사용 중'. 이름은 `User.register`에서 공백 정리 · 비면 null · 20자(코드 포인트) 초과 금지.
> - **약관 초기 데이터는 Flyway `V2__init_seed_data.sql`**(SERVICE · PRIVACY 필수, MARKETING 선택, 1.0). SERVICE · PRIVACY **1.1**도 같은 파일에 있습니다(2026-11-25 시행, 탈퇴 · 재가입 · 파기 조항, `requires_reconsent = false`라 1.0 동의를 그대로 인정). 필수 여부는 DB(`is_required`)를 따르고, 종류마다 시행일이 지난 최신 버전으로 동의를 기록. 약관을 바꿀 때는 새 버전 행을 넣는 새 마이그레이션 추가. **버전 행과 그 조항(`terms_sections`)은 같은 마이그레이션에 넣습니다** (조항 없이 버전만 넣으면 시행일부터 전문 조회가 빈 본문으로 200을 줌).
> - **동시 가입:** 서비스가 먼저 확인해 정확한 사유를 알려 주고, 동시에 사전 확인을 통과한 경우는 DB UNIQUE가 막습니다. 어댑터가 `saveAndFlush` 후 제약 이름(`uk_users_username_lower` · `uk_users_email_lower` · `uk_user_social_accounts_provider_id`)으로 `USERNAME_TAKEN` · `EMAIL_ALREADY_REGISTERED` · `SOCIAL_ACCOUNT_ALREADY_LINKED`로 바꿉니다.
> - 사진은 클라이언트가 주소를 보내지 않고 `useSocialProfileImage` 여부만 보내며, 서버는 임시 가입 토큰에 있는 주소만 씁니다(임의 URL 저장 방지).

> **로그인 수단 연결 결정 (6단계)**
> - 카카오 · Google을 한 계정에 함께 연결할 수 있고(제공자마다 하나), **가입할 때 쓴 수단은 해제할 수 없습니다.** 가입 수단 = 가장 먼저 연결된 소셜 계정(id가 가장 작은 행). 그 행은 지울 수 없어 계속 첫 번째로 남으므로 DB 컬럼 없이 판별하고, '마지막 남은 수단 해제'도 저절로 생기지 않습니다.
>   - 검토한 다른 안: 연결 없음(복구 수단 없음), 자체 로그인(비밀번호 · 재설정 메일/SMS · 무차별 대입 방어가 필요하고 소셜 전용 정책이 바뀜), 카카오톡 메시지로 재설정(카카오를 잃으면 받을 수 없음). 소셜과 무관한 복구가 필요해지면 휴대폰 본인확인을 붙입니다.
> - **연결 시작:** CSRF 보호된 `POST /me/social-accounts/{provider}` → 서명 연결 토큰(`token_type=link`, sub=회원 id, provider, 5분)을 붙인 시작 주소. 시작할 때 `LinkAwareAuthorizationRequestResolver`가 ① 토큰이 유효하고 같은 제공자용인지 ② 로그인 쿠키(`pickong_at`)의 회원과 같은지 확인합니다. 둘 다 맞아야 회원 id를 OAuth 시작 정보에 넣어 서명된 state 쿠키로 콜백까지 가져갑니다. 다른 사이트가 링크로 연결을 시작시키거나, 새어 나간 주소를 남이 쓰는 것을 막습니다. 토큰은 1회용 기록 없이 짧은 만료로만 제한(로그인 쿠키가 함께 있어야 쓸 수 있어서).
>   - OAuth 시작 필터가 JWT 쿠키 필터보다 앞에 있어 resolver가 쿠키를 직접 검증합니다. 시작 단계 예외는 Spring 기본값이 500이라, 시작 필터에도 `OAuth2LoginFailureHandler`를 연결했습니다(`withObjectPostProcessor`). 그래서 모르는 제공자로 시작해도 이제 `/login?error=OAUTH_FAILED`.
> - 연결할 때는 `prompt=select_account`로 제공자의 계정 선택 화면을 띄웁니다(브라우저에 다른 사람 계정이 로그인돼 있어도 모르고 연결하지 않게). 일반 로그인은 Google만 띄웁니다(Google은 한 번 고른 계정으로 바로 통과시켜서, 이미 다른 수단으로 가입된 이메일로 실패하면 다른 Google 계정으로 다시 시도할 수 없기 때문). 카카오 로그인은 그대로.
> - **콜백 규칙(`SocialAccountService.link`):** 회원 상태(ACCOUNT_UNAVAILABLE) → 이미 내 계정에 연결된 같은 계정이면 그대로 성공 → 남의 계정이면 SOCIAL_ACCOUNT_ALREADY_LINKED → 같은 제공자의 다른 계정이 있으면 PROVIDER_ALREADY_LINKED → 인증된 이메일이 다른 회원의 소셜 계정에 있으면 EMAIL_ALREADY_REGISTERED. 동시 요청은 DB UNIQUE가 막고 어댑터가 제약 이름(`uk_user_social_accounts_user_provider` 추가)으로 같은 코드로 바꿉니다. 로그인 세션 쿠키는 건드리지 않습니다.
> - 해제는 찜콩 DB에서만(카카오 unlink · Google revoke는 호출하지 않음, 제공자 토큰을 저장하지 않으므로). 탈퇴할 때도 같습니다(아래 '회원 탈퇴 결정').

> **내 정보 · 프로필 수정 결정 (7단계)**
> - **Flyway V3:** `users.region VARCHAR(20)`(활동 지역), `users.username_changed_at TIMESTAMPTZ`(마지막 아이디 변경 시각) 추가 (ERD 반영 필요).
> - **아이디는 14일에 한 번.** 가입 후 첫 변경은 바로 가능(온보딩 오타 수정). 지금과 같은 아이디를 보내면 변경으로 치지 않습니다(프로필 편집은 아이디를 늘 함께 보냄). 다음 변경 가능 시각은 `GET /me`의 `usernameChangeableAt`(지금 가능하면 null). 예전 아이디 보호(다른 사람이 바로 가져가는 것 방지)는 하지 않았고, 필요해지면 아이디 이력 테이블로 추가합니다.
> - **PATCH는 보낸 항목만 변경**, `null`은 지우기(아이디는 지울 수 없어 400). Jackson 3은 record · Optional로 '없음'과 'null'을 구분하지 못해, 요청 DTO는 setter가 불린 항목만 기록합니다. 한 항목이라도 틀리면 아무것도 저장하지 않습니다.
> - 규칙은 domain(`User.changeUsername` · `rename` · `changeBio` · `changeRegion`): 앞뒤 공백 정리 → 비면 null → 이름 20 · 소개 150 · 지역 20자(코드 포인트). 사용 중 · 예약어 확인은 `UserProfileService`.
> - **저장은 프로필 컬럼만 UPDATE**(`UserJpaRepository.updateProfile`). 엔티티 전체를 저장하면 같은 순간 다른 모듈이 바꾼 `follower_count` · `feed_count`를 옛 값으로 덮을 수 있어서입니다.
> - 응답의 `id`는 `users.public_id`(UUID, 순번 노출 방지). `postCount` · `followerCount` · `followingCount`는 users의 집계 컬럼(피드 · 팔로우 기능 전까지 0), `isCreator`는 크리에이터 기능 전까지 false.
> - `isUsernameAvailable`은 `UserAccountService`(auth 전용)에서 `UserProfileService`로 옮겼습니다(Query · Command 유스케이스를 함께 구현).

> **추천 탭 지역 필터 (#122)**
> - **지역 이름은 좌표로 DB가 채웁니다.** `region_boundaries`(시군구 경계 252곳, SGIS 2025년 2분기, 약 30m 단순화)와 트리거 `trg_places_region`이 장소를 만들거나 위치를 옮길 때 `places.region`을 "서울특별시 마포구" · "경기도 수원시 장안구" 형식으로 채웁니다. 경계 틈 · 해안은 500m 안의 가장 가까운 곳, 그 밖(해외)은 NULL.
> - **필터:** `GET /feeds?tab=recommended&region=` · `GET /feeds/places`. 쉼표로 최대 20개, 하나라도 맞는 장소가 태그된 게시물. "경기도 수원시"는 아래 구까지. 경계 데이터에 없는 지역(`서울특별시 없는구`)이거나 20개를 넘으면 400 `FEED_INVALID_REGION`. 팔로잉 탭은 `region`을 무시합니다.
> - 검토한 다른 안: 지도 API로 좌표 → 행정구역 변환(결과를 DB에 저장하는 것이 이용 정책에 걸릴 수 있음), 주소 글자 비교(핀 · GPS 장소는 주소가 없음).
> - **경계 근처:** 지역은 주소가 아니라 좌표로 정합니다. 단순화 오차(약 30m)와 좌표 위치 때문에 도로가 구 경계인 곳은 주소와 다를 수 있고, 따로 바로잡지 않습니다.
> - **한계:** 2026년 행정구역 개편(인천 · 화성 · 광주 · 전남)은 반영 전입니다. 새 경계 파일이 나오면 표를 바꾸고 `region`을 다시 계산하며, 프론트 `regions.ts`도 함께 바꿉니다.

> **추천 탭: 취향 · 탐색 섞기 (#602)**
> - 점수로 정렬하지 않음: 점수는 시간이 지나 바뀌어서 cursor로 다음 페이지를 읽으면 글이 중복되거나 빠질 수 있기 때문입니다. 대신 최신순 두 줄기를 섞어 한 페이지를 채웁니다.
> - **줄기 A 취향:** 내 장소 취향(관심사 `PLACE` 묶음, #595)의 짝 카테고리(`UserInterestUseCase.getPlaceCategories`)와 같은 카테고리의 장소가 하나라도 태그된 글. **줄기 B 탐색:** 그 밖의 글(취향을 고르지 않았으면 모든 글). 두 줄기는 `FeedRecommendationQueryAdapter`(`query/`)의 같은 SQL에서 카테고리 조건만 `EXISTS` / `NOT EXISTS`로 달라서 같은 글이 겹치지 않습니다. 기본 조건(다른 사람의 PUBLIC, 차단 · 비활동 작성자 · 삭제 · 숨김 제외)과 지역 필터는 두 줄기 모두 같습니다.
> - **섞기(`RecommendationMixer`):** 취향 탐색 취향 탐색 취향을 반복해 3 : 2(limit 20이면 12 : 8). 한쪽이 모자라면 다른 쪽으로 채워서 일치 글이 적어도 피드가 비지 않고, 취향이 없으면 지금과 같은 최신순입니다.
> - **cursor:** `RecommendedCursor` = 줄기별 `FeedCursor` 둘, 문자열은 `r.취향.탐색`(읽지 않은 줄기는 빈칸). 줄기에서 **쓴 만큼만** 넘기고, 후보를 limit+1개씩 받아 남은 것이 있으면 `hasNext`입니다. 줄기가 하나이던 때 받은 cursor(`FeedCursor` 문자열)도 받아 두 줄기가 그 글 다음부터 읽습니다. 형식이 틀리면 400 `INVALID_CURSOR`.
> - **관심사를 바꾸면:** 분류는 요청마다 최신 관심사로 하지만 cursor는 이전 분류의 위치라, 페이지를 넘기던 중에 관심사를 바꾸면 글이 겹치거나 빠질 수 있습니다. 서버 cursor는 늘리지 않고, 관심사 수정 화면(후속)이 수정에 성공하면 추천 목록 캐시를 지워 첫 페이지부터 다시 받게 합니다. 줄기에서 쓴 글이 두 쿼리 사이에 지워져도 살아 있는 마지막 글 다음으로 넘겨 이미 돌려준 글이 다시 나오지 않습니다.
> - **하지 않은 것(후속):** 같은 작성자 연속 노출 제한(줄기에서 건너뛰면 cursor가 그 글을 건너뛰어 버려서 방식을 따로 정해야 함), 지도 탭 추천(`/feeds/places`), 인기 가중, 이미 본 글 빼기(조회 기록 없음), 분위기 · 동행 · 코스 스타일 태그 활용(게시물 쪽에 비교할 데이터가 없음).

> **회원 탈퇴 결정 (user · auth · feed 구현 완료, #103)**
> - **30일 유예 후 익명화.** `POST /me/withdrawal` → `WITHDRAWN_PENDING`: 바로 모든 세션을 폐기하고, 프로필 · 게시물이 남에게 보이지 않습니다. 30일이 지나면 예약 작업(`user/adapter/in/scheduler`)이 익명화해 `WITHDRAWN`으로 바꿉니다.
>   - 익명화: 이름 · 이메일 · 프로필 사진 · 소개 · 활동 지역을 지우고, 소셜 연결(`user_social_accounts`)을 삭제하고, 아이디를 내부 값(예: `deleted_{id}`)으로 바꿉니다. **원래 아이디는 다른 사람이 다시 쓸 수 있습니다.** `users` 행은 남깁니다(댓글 · 신고 등이 FK로 가리킴).
>   - 검토한 다른 안: 즉시 익명화(실수로 탈퇴해도 복구 불가, 제재 회피 재가입을 못 막음), 유예하되 복구 없음(회원에게 유예의 이점이 없음).
> - **탈퇴 취소:** 유예 기간에 같은 소셜 계정으로 로그인하면 새 가입이 아니라 탈퇴 취소 화면으로 보냅니다. 취소하면 `ACTIVE`로 돌아오고 숨겼던 게시물이 다시 보입니다. 취소 흐름은 아래 '회원 탈퇴 구현'.
> - **재가입:** 유예 기간에는 소셜 연결이 남아 있어 같은 계정으로 새로 가입할 수 없습니다(로그인하면 탈퇴 취소로). 익명화한 뒤에는 연결이 지워져 같은 소셜 계정으로 새 회원으로 가입할 수 있습니다. 소셜 식별자를 따로 보관해 막는 방식은 제재 기능(moderation)이 생길 때 검토합니다.
> - **게시물 · 댓글:** 게시물은 유예 기간에 숨기고 익명화할 때 삭제(`deleted_at`). 댓글은 남기고 작성자를 "탈퇴한 사용자"로 보여 줍니다(다른 사람의 대화 흐름 유지).
>   - **숨김은 작성자 상태로 합니다.** feed의 게시물 조회는 작성자(`users.status`)가 `ACTIVE`가 아닌 게시물을 빼고 보여 줍니다(`WITHDRAWN_PENDING` · `WITHDRAWN` 제외). 게시물 데이터를 바꾸지 않으므로 탈퇴를 취소하면 바로 다시 보이고, 숨김 · 해제 이벤트가 필요 없어 이벤트가 유실돼도 어긋나지 않습니다. 댓글의 "탈퇴한 사용자" 표시도 같은 기준입니다.
>   - **피드 구현 (#103 PR A):** 정지(`SUSPENDED`) · 영구 정지(`BANNED`)도 `ACTIVE`가 아니라 같이 숨깁니다. 작성자 본인과 관리자는 봅니다. 상세 · 좋아요 · 북마크 · 댓글은 `Feed.ensureReadable`이 판단합니다(`JpaFeedAdapter`가 `FeedAuthorStatusQueryPort`로 작성자 상태를 채움). 목록은 SQL에 넘겨 페이지 크기가 어긋나지 않게 합니다: 추천 탭은 차단 회원과 함께 제외 목록으로, 팔로잉 탭은 팔로우 목록에서 빼고, 프로필은 남이 보면 `UserQueryUseCase.getActiveByUsername`(404 `USER_NOT_FOUND`), 지도는 `FeedPlaceQueryAdapter` SQL의 `users.status` 조건. `users`는 피드의 `query/FeedAuthorStatusQueryAdapter`에서만 읽습니다(6.1). **다른 모듈이 `feeds`를 직접 읽는 SQL(채팅 게시물 카드, 저장 장소 출처, 알림)은 각 모듈이 같은 조건을 넣어야 합니다(#103에 목록).**
>   - **피드 익명화 정리 (#103):** `feed/adapter/in/event/FeedWithdrawalListener`가 `UserWithdrawnEvent`를 받아 그 회원의 게시물을 소프트 삭제하고 `users.feed_count`를 맞춥니다. 댓글 작성자는 `WITHDRAWN_PENDING` · `WITHDRAWN`이면 응답의 `author.id`가 null, 이름이 "탈퇴한 사용자"입니다(아이디 · 사진 · 지역 없음). `social/adapter/in/event/SocialWithdrawalListener`는 같은 이벤트로 팔로우를 양쪽 모두 지우고 상대의 팔로워 · 팔로잉 수를 줄입니다(차단은 남김). 지운 팔로우가 다시 생기지 않게 `follow()`는 대상이 `WITHDRAWN_PENDING` · `WITHDRAWN`이면 404 `USER_NOT_FOUND`입니다(정지 회원은 그대로). **좋아요 · 북마크와 그 숫자는 남깁니다**(남의 화면에 이름이 드러나지 않고, 지우면 집계 보정이 필요). 게시물 사진은 연결(`feed_photos`, 한마디 포함)을 지워 게시물 사진 정리 작업(#171)이 기록 · 저장소 파일을 파기합니다. 처리 대기 신고의 증거 사진(#362)과 컬렉션 표지는 그 작업이 남깁니다.
>   - 검토한 다른 안: `feeds.hidden_at`(신고 숨김과 섞여 탈퇴를 취소할 때 신고로 숨긴 글까지 다시 보임), 별도 컬럼 `withdrawal_hidden_at`(마이그레이션과 숨김 · 해제 이벤트가 필요하고, 이벤트가 유실되면 어긋남), `hidden_at` + `hidden_reason`(신고로 숨긴 글의 작성자가 탈퇴하면 사유를 하나밖에 담지 못해 같은 문제가 남음).
> - **각 모듈의 회원 데이터:** 회원이 만든 개인 데이터(게시물 · 저장 장소 · 컬렉션 · 일정 등)는 각 모듈이 익명화 이벤트(`UserWithdrawnEvent`)를 받아 지웁니다. 남의 화면에 남는 기록(댓글 · 신고 · 장소 제보)은 지우지 않습니다.
>   - **정리는 익명화와 같은 트랜잭션의 동기 이벤트(`@EventListener`)로 합니다.** 한 모듈이라도 실패하면 익명화까지 되돌아가 회원이 `WITHDRAWN_PENDING`으로 남고, 다음 날 예약 작업이 그 회원을 다시 집어 처음부터 처리합니다(회원마다 트랜잭션을 나눠 한 명의 실패가 다른 회원을 막지 않음). 그래서 '익명화됐는데 데이터가 남음' 상태가 생기지 않고 모듈별 재처리 작업이 필요 없습니다. 실패한 회원은 로그에 남깁니다.
>   - 검토한 다른 안: 커밋 후 이벤트 + 모듈별 재처리 작업(`status = WITHDRAWN`인데 남은 데이터를 찾아 다시 지움). 모듈 오류가 익명화를 막지 않지만, 모듈마다 재처리 작업이 필요하고 그동안 데이터가 남습니다.
>   - 구독하는 모듈은 각 리스너가 여러 번 불려도 결과가 같게(이미 지운 것은 건너뛰게) 만듭니다.
> - **저장 장소 · 컬렉션 (#357):** 저장 장소(메모 · 방문 표시 · 사진 연결 포함)는 지우고, 컬렉션은 판매한 것까지 회원이 직접 지울 때처럼 소프트 삭제(`deleted_at`) · 판매 중지합니다.
>   - **판매한 컬렉션도 행을 남기는 이유:** `collection_purchases` · `collection_versions`가 컬렉션을 `RESTRICT`로 가리키고, 구매자가 산 버전(스냅샷)은 저장 장소가 아니라 `places`를 복사해 두어 계속 열람합니다. 구매 · 환불 · 정산 기록은 payment · settlement · creator가 지금처럼 다룹니다.
>   - 남이 이 회원의 컬렉션에서 가져간 저장 장소는 그 회원의 것이라 남깁니다(출처는 삭제된 컬렉션이라 기존 `deleted_at` 조건으로 가려짐).
>   - 검토한 다른 안: 판매 기록이 있는 컬렉션은 남기기(탈퇴 회원의 컬렉션이 계속 보이거나 별도 숨김 규칙이 필요), 판매 기록이 있으면 탈퇴 막기(회원이 탈퇴할 방법이 없어짐).
> - **소셜 제공자:** 찜콩 DB에서만 연결을 지웁니다(카카오 unlink · Google revoke 호출 안 함). 카카오 · Google 계정 설정의 '연결된 앱'은 회원이 직접 끊습니다.
> - **탈퇴 사유:** 사유와 기타 입력, 날짜만 저장하고 회원 id는 남기지 않습니다(통계용, 익명화 뒤에도 개인과 연결되지 않게). `withdrawal_reasons`(V11)는 **시각 대신 날짜(`requested_on DATE`)**만 둡니다. 정확한 시각을 남기면 `users.withdrawal_requested_at`과 맞춰 보고 누구의 사유인지 알아낼 수 있기 때문입니다.
> - **안내 문구:** 결제 기록 보관 · 크리에이터 정산 안내는 그 기능을 만들 때 약관과 함께 넣습니다. 탈퇴 · 재가입 · 파기 조항은 약관 1.1에 넣습니다(먼저 새 버전 재동의 #99).
>
> **볼 수 없게 된 게시물의 내 댓글 · 반응 (#233 결정):** 게시물을 볼 수 없으면(비공개 전환 · 숨김 · 차단 · 작성자 비활성) 내 댓글 삭제 · 좋아요 · 북마크 취소도 같은 404입니다. 삭제만 따로 열면 게시물이 아직 있는지 드러나고 별도 경로가 필요해, 지금 동작을 유지합니다.
>
> **회원 탈퇴 구현 (user · auth)**
> - **탈퇴 신청 `POST /me/withdrawal {reason, detail}`:** 컨트롤러는 auth(`WithdrawalController`)에 있습니다. 회원 상태는 user가 바꾸지만, 세션 폐기 · 쿠키 삭제는 auth가 해야 해서입니다(가입 완료와 같은 방식). 순서: `UserWithdrawalUseCase.requestWithdrawal`(사유 확인 → `WITHDRAWN_PENDING` → 사유 저장, 한 트랜잭션) → 커밋 뒤 `TokenUseCase.revokeAllSessions`(모든 기기) → 이 브라우저의 쿠키 삭제 → 204.
>   - 세션 폐기를 이벤트(`UserWithdrawalRequestedEvent`) 대신 직접 부릅니다. 같은 요청 안에서 쿠키도 지워야 해서 어차피 auth가 이어 받기 때문입니다. 폐기가 혹시 실패해도 탈퇴 중인 회원은 재발급이 거절됩니다(`canLogin`). Access Token도 매 요청 ACTIVE 여부를 검사하므로 탈퇴 중 재탈퇴 요청은 401입니다. 복구 쿠키를 이용하는 탈퇴 취소는 유지합니다.
>   - 본문이 있는 요청이라 `DELETE /me` 대신 `POST`로 했습니다. DELETE 본문은 HTTP에서 의미가 정해져 있지 않아 버려질 수 있고, 바로 지우는 것이 아니라 '신청'이기 때문입니다.
>   - 사유: `RARELY_USED` · `MISSING_FEATURE` · `PRIVACY` · `OTHER_SERVICE` · `ETC`(대소문자 무관). ETC는 내용 필수, 내용은 300자(프론트 입력 제한과 같음). 틀리면 400 `INVALID_WITHDRAWAL_REASON`, 비ACTIVE 계정의 Access Token은 인증 단계에서 401로 거절합니다. 인증 이후 요청 중 계정 상태가 바뀌면 도메인 검증에서 409 `WITHDRAWAL_NOT_ALLOWED`가 가능합니다.
> - **탈퇴 취소:** 유예 중 회원이 소셜 로그인하면(`LoginService`) 로그인 세션 대신 **탈퇴 취소 토큰**(서명 JWT `token_type=withdrawal_restore`, 10분, 쿠키 `pickong_restore`, Path=/api/v1/auth)을 주고 `/account/restore`로 보냅니다. 탈퇴 중인 계정에 로그인 세션을 만들지 않고, 로그인 · 재발급 규칙(`canLogin`: ACTIVE만)을 바꾸지 않으려는 것입니다. 가입 토큰과 같은 방식입니다.
>   - `GET /auth/withdrawal`(탈퇴 상태) · `POST /auth/withdrawal/cancel`(취소 → ACTIVE, 세션 발급, 취소 쿠키 삭제) · `DELETE /auth/withdrawal`(그만두기, 쿠키만 삭제). 쿠키가 없거나 만료면 401 `RESTORE_SESSION_EXPIRED`.
>   - **30일이 지나면 익명화 전이라도 취소할 수 없습니다**(409 `WITHDRAWAL_NOT_CANCELLABLE`, 로그인은 `ACCOUNT_UNAVAILABLE`). 예약 작업이 하루 한 번이라 생기는 틈에 취소되면 정책(30일)과 어긋나기 때문입니다.
> - **익명화 예약 작업:** `user/adapter/in/scheduler/WithdrawalAnonymizationScheduler`, 매일 04:30(한국 시간, `pickong.user.withdrawal.anonymize-cron`). 만료 토큰 정리(04:00)와 겹치지 않게 30분 뒤입니다. 대상 id를 500명씩(`pickong.user.withdrawal.anonymize-batch-size`) 마지막으로 읽은 id 다음부터 나눠 읽어 한 번 실행에서 모두 처리하고(#111), **회원마다 트랜잭션**(`UserWithdrawalUseCase.anonymize`)으로 처리하며, 그 안에서 다시 읽어 지금도 대상인지 확인합니다. 실패한 회원은 로그(error)에 남기고 다음 회원으로 넘어갑니다.
>   - 순서: `UserWithdrawnEvent` 동기 발행(auth `UserWithdrawnListener`: 소셜 연결 · Refresh Token 삭제, 이후 feed 등) → 회원 행 익명화(`updateAnonymized`, 개인정보 컬럼만 UPDATE해 집계 컬럼을 덮어쓰지 않음).
>   - 익명화 아이디는 `deleted_{id}`이고, **`deleted_`로 시작하는 아이디는 예약어**(`Username.isReserved`)라 회원이 가져갈 수 없습니다. 겹치면 UNIQUE 위반으로 익명화가 실패하기 때문입니다.

### user
| 메서드 | 경로 | 입력 포트 · 메서드 | 비고 |
| --- | --- | --- | --- |
| GET | `/auth/username-availability` | `UserQueryUseCase.isUsernameAvailable` | 경로는 auth지만 데이터는 user. 대소문자 무시, 예약어는 사용 중 |
| GET | `/me` | `UserQueryUseCase.getMe` | 프론트 UserDto 모양 + `usernameChangeableAt` |
| PATCH | `/me` | `UserCommandUseCase.updateProfile` | 보낸 항목만 변경 (아이디 · 이름 · 소개 · 활동 지역) |
| PUT · DELETE | `/me/profile-image` | `UserCommandUseCase.changeProfileImage` | 프로필 사진 바꾸기 `{ mediaId }` · 기본 이미지로(#459, common 5.23). 200 `GET /me`와 같은 모양. 사진은 media의 `ensureAttachableToProfileImage`(내가 올리고 확인이 끝난 `PROFILE_IMAGE`, 사진 행을 이 트랜잭션 끝까지 잠금)로 확인하고 받은 공개 주소를 `users.profile_image_url`에 저장(`updateProfileImage`, 집계 컬럼은 건드리지 않음). 바꾸기 전 사진 파일은 지우지 않음(그룹 대표 사진과 같음) |
| GET | `/users/{username}` | `UserQueryUseCase.getProfile` | 프론트 UserDto 모양(`usernameChangeableAt` 없음). 대소문자 무시, ACTIVE 회원만(그 외 404 `USER_NOT_FOUND`). `isFollowing`은 보는 사람이 이 회원을 팔로우하는지(본인은 false). user는 social을 부를 수 없어서(6.2) `query/UserQueryAdapter`가 `follows`를 읽음(6.1, #234). 차단(#179): 같은 어댑터가 `user_blocks`를 양방향으로 한 번에 읽어, 상대만 나를 차단했으면 없는 회원처럼 404 `USER_NOT_FOUND`(게시물 상세와 같은 기준), 내가 차단했으면(서로 차단 포함) 프로필은 보이고 `isBlocked=true` · `isFollowing=false`(프론트가 게시물 · 컬렉션 대신 [차단 해제]를 보여 줌). 지금은 로그인 필요: 공개로 열면 Access Token이 만료된 채 내 프로필을 열 때 401(재발급)이 오지 않고 `isMe=false`로 보임 |
| GET | `/search?type=user` | `UserSearchUseCase.search` | 통합 검색 중 사용자(#367, common 5.20, 아래 '통합 검색 · 장소 검색'). 아이디만, ACTIVE 회원 · 차단 사이 제외. 예전 설계의 `/users/search`는 만들지 않음 |
| GET · PUT | `/me/notification-settings` | `UserSettingsUseCase.getNotificationSettings / updateNotificationSettings` | 푸시 알림 설정 + 일정 알림 시각(#479). 마케팅 수신은 없음(terms가 기준) |
| GET | `/interests` | `UserInterestUseCase.catalog` | 관심사 목록(#595, 로그인 불필요). 목록은 `Interest` · `InterestGroup` enum(user `domain/vo`)이 정하고 DB 테이블이 없음. 코드는 DB에 저장되므로 이름을 바꾸지 않음 |
| GET · PUT | `/me/interests` | `UserInterestUseCase.getInterests / replaceInterests` | 내 관심사(#595). 검증은 `InterestSelection`(모르는 코드 · 중복 → `INVALID_INTEREST`, 묶음별 개수 → `INTEREST_COUNT_OUT_OF_RANGE`). 저장은 `user_interests`(V202612091000, `(user_id, code)` UNIQUE, ON DELETE CASCADE): 회원 행 `FOR UPDATE` → 지우고 다시 넣기라 같은 회원의 동시 수정도 UNIQUE 오류가 없음. 가입 완료(auth `SignUpService`)가 같은 트랜잭션에서 부르고, 탈퇴 익명화(`UserWithdrawalService.anonymize`)가 지움 |
| GET · PUT | `/me/default-visibility` | `UserSettingsUseCase.getDefaultVisibility / updateDefaultVisibility` | 새 게시물 · 컬렉션의 기본 공개 범위(#482) `{ post, collection }`. `user_settings.default_feed_visibility`(기본 `PUBLIC`) · `default_collection_visibility`(기본 `PRIVATE`), CHECK 세 값. 지도 설정과 같이 저장한 적이 없으면 GET은 기본값을 주고 행을 만들지 않으며, PUT은 두 컬럼 · `updated_at`만 바꾸는 `INSERT … ON CONFLICT` 한 문장. 요청은 `JsonNode`로 받아 정확히 세 값인지 봄. 서버는 값만 저장하고 만들기 API는 바꾸지 않음 |
| GET · PATCH | `/me/map-settings` | `UserSettingsUseCase.getMapSettings / updateMapSettings` | 지도 표시 범위(#300) `{ mapScope }`: `MINE_AND_FEED`(기본) · `ALL` · `MINE_ONLY`. 정확한 값이 아니면 400 `INVALID_INPUT` |

> **푸시 알림 설정 구현 (#100):**
> - **경로:** 예전 `/me/settings`(사용자 설정 전체)를 프론트 · mock이 쓰던 `/me/notification-settings`로 바꿨습니다. 지도 설정은 `/me/map-settings`로 경로가 따로 있어 `/me/settings`에는 알림만 남기 때문입니다.
> - **저장:** `user_settings`(V37, 회원마다 한 줄, PK = FK `users(id)` ON DELETE CASCADE). 2단계 테이블이라 domain 모델 없이 `NotificationSettings` dto로 주고받습니다. 저장한 적이 없으면 GET은 기본값(모두 켬)을 주고 행을 만들지 않습니다. PUT은 `INSERT … ON CONFLICT (user_id) DO UPDATE` 한 문장이라 처음 저장하는 요청이 동시에 와도 PK 오류 없이 행은 하나입니다.
> - **검증:** PUT은 설정 전체를 받습니다. 켜고 끄는 값은 JSON true · false만(빠짐 · 숫자 · 문자열이면 400 `INVALID_INPUT`, 약관 PATCH와 같은 방식).
> - **일정 알림 시각 (#479):** 같은 행의 `plan_reminder_day`(`DAY_BEFORE` · `SAME_DAY`) · `plan_reminder_hour`(6~23, CHECK, 기본 전날 20시)를 `NotificationSettings.planReminderTime`(`PlanReminderTime`)으로 주고받습니다. 요청은 `JsonNode`로 받아 `day`가 두 값 중 하나이고 `hour`가 범위 안의 정수인지 직접 봅니다. PUT에서 빠지면 `UserSettingsService`가 저장된 값(없으면 기본값)을 채워 저장합니다(이전 화면 호환). 이 시각으로 notification의 일정 알림 스케줄러가 대상을 찾습니다.
> - **지도 표시 범위 (#300):** 같은 `user_settings` 행의 `map_scope`(V50, `VARCHAR(20) NOT NULL DEFAULT 'MINE_AND_FEED'`, CHECK 세 값). 알림 설정과 같이 저장한 적이 없으면 GET은 기본값을 주고 행을 만들지 않으며, PATCH는 `map_scope` · `updated_at`만 바꾸는 `INSERT … ON CONFLICT` 한 문장이라 알림 설정을 덮어쓰지 않습니다. 서버는 값만 저장하고, 어떤 층을 그릴지는 프론트가 정합니다(내 장소 `/saved-places`, 게시물 장소 `/feeds/places/in-bounds`, SYSTEM 장소 `/places?system=true`). 요청은 `JsonNode`로 받아 문자열이 정확히 세 값 중 하나인지 봅니다(enum으로 받으면 숫자 · 대소문자 처리가 Jackson 설정에 따라 달라짐).
> - **방해 금지 시간은 두지 않았습니다.** 껍데기 화면에만 있던 항목이고 요구사항에 없습니다. 푸시 발송(#383)에서도 넣지 않았습니다.
> - **마케팅 수신은 terms가 기준입니다.** 화면의 '이벤트 · 혜택'은 마케팅 정보 수신 동의 그 자체라, 동의 · 철회 일시를 남기는 `user_terms_agreements`가 하나뿐인 기준입니다. 알림 설정에 따로 두면 두 값을 맞추는 작업이 필요하고, 설정 API가 terms를 부르면 user → terms 의존이 생깁니다(user는 프로필 사진 확인용 media 외에는 다른 모듈에 의존하지 않음, 6.2). 그래서 화면이 약관 API(`PATCH /me/agreements`)를 직접 부릅니다. 나중에 마케팅 푸시를 보내는 쪽이 terms의 동의 상태를 확인합니다.
> - 푸시 발송(#383)이 이 설정을 `UserSettingsUseCase.getNotificationSettings`로 읽어 보낼지 정합니다(notification 'notification' 절의 푸시 구현).

### social
| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| POST · DELETE | `/users/{username}/follow` | `RelationCommandUseCase.follow / unfollow` |
| GET | `/users/{username}/followers`, `/following` | `FollowListQueryUseCase.followersOf / followingOf` (#358) |
| POST · DELETE | `/users/{username}/block` | `RelationCommandUseCase.block / unblock` |
| GET | `/me/blocks` | `RelationQueryUseCase.myBlocks` |

> **팔로워 · 팔로잉 목록 (#358)**
> - `GET /users/{username}/followers` · `/following` → 프론트 `UserDto[]`(프로필 응답과 같은 모양), 최근 팔로우순, 페이지를 나누지 않음(화면이 받은 목록 안에서 찾음). 로그인 필요.
> - 대상은 프로필과 같은 기준: 없거나 정상(ACTIVE)이 아니면 404 `USER_NOT_FOUND`, 상대만 나를 차단했으면 404, 내가 차단했으면 빈 목록.
> - 목록에서 빼는 사람: 정상이 아닌 회원(탈퇴 중 · 정지), 나와 차단 사이인 회원(어느 쪽이든). 그래서 프로필의 팔로워 수(`users.follower_count`)와 목록 길이가 다를 수 있습니다.
> - 각 줄의 `isFollowing`은 보는 사람이 그 회원을 팔로우하는지입니다. SQL은 `query/FollowListQueryAdapter`가 `follows` · `user_blocks` · `users`를 읽습니다(6.1).

> **차단 (#179, V33 `user_blocks`)**
> - 기록은 한 방향(blocker → blocked)이지만 **효과는 양방향**입니다. 둘 중 누가 차단했든 `relationOf`가 `ViewerRelation.BLOCKED`를 돌려주고, `Visibility.allows(BLOCKED)`는 공개 범위와 상관없이 false입니다. 그래서 `relationOf` → `ensureReadable`을 거치는 게시물 상세 · 좋아요 · 북마크 · 댓글 달기 · 댓글 보기는 모두 404입니다(본인 글은 OWNER가 먼저라 그대로 보임).
> - 차단: 201. 자기 자신 400 `CANNOT_BLOCK_SELF`, 없는 회원 404 `USER_NOT_FOUND`, 이미 차단 409 `ALREADY_BLOCKED`("이미 차단된 회원입니다"). 동시에 두 번 와도 `INSERT … ON CONFLICT DO NOTHING`으로 1행만 남고 나머지는 409입니다. 같은 트랜잭션에서 **서로의 팔로우를 모두 끊고** 끊은 관계마다 팔로워 · 팔로잉 수를 줄입니다.
> - 해제: 204. 내 차단만 풀 수 있고(상대가 나를 차단한 것은 못 풂), 없으면 404 `BLOCK_NOT_FOUND`. 끊었던 팔로우는 되살리지 않습니다.
> - 차단한 사이의 팔로우: 내가 차단했으면 409 `CANNOT_FOLLOW_BLOCKED`, 상대가 나를 차단했으면 없는 회원처럼 404 `USER_NOT_FOUND`.
> - `GET /me/blocks?limit=1~50&cursor=`: 최근 차단순 커서 페이지(`{users, nextCursor, hasNext}`, cursor = 차단 행 id). 회원 정보는 `query/BlockListQueryAdapter`가 `users`를 JOIN해 읽고(6.1), 공개 id · 아이디 · 표시 이름(없으면 아이디) · 프로필 사진 · 차단 시각만 내보냅니다. 탈퇴한 회원도 풀 수 있게 남깁니다.
> - 다른 모듈은 공개 범위 없이 차단만 볼 때 `RelationQueryUseCase.isBlockedEitherWay`를 씁니다. 누가 차단했는지에 따라 알리는 방식이 다르면(내가 차단: 해제 안내, 상대가 차단: 드러내지 않음) 한 방향만 보는 `hasBlocked(blocker, blocked)`를 씁니다(DM #256).
> - **동시 요청:** 팔로우 · 언팔로우 · 차단 · 해제는 시작할 때 두 회원 쌍 잠금(`RelationRepository.lockPair`, PostgreSQL `pg_advisory_xact_lock`)을 잡습니다. 잠금이 없으면 팔로우가 "차단 없음"을 확인한 직후 차단이 커밋되고, 그 뒤 팔로우가 저장돼 차단과 팔로우가 함께 남습니다(`BlockFollowConcurrencyIntegrationTest`로 재현 · 확인). 작은 id → 큰 id로 만든 키 하나라 (A, B)와 (B, A)가 같은 잠금이고 교착이 없습니다. `users` 행 잠금은 user 모듈 테이블이라 쓰지 않습니다.
> - **비로그인:** 차단은 계정 기준이라 로그아웃한 상태에서 보는 전체 공개 글은 막지 못합니다(비로그인 열람을 허용하는 한 생기는 한계, 인스타그램도 같음).
> - **목록에서 빼기 (2단계):** feed는 `user_blocks`를 직접 읽지 않고 `RelationQueryUseCase.blockedUserIds`(차단 사이인 회원 id, 양방향)를 받아 JPA 쿼리에 `작성자 NOT IN`으로 넣습니다(팔로잉 탭의 `getFollowingIds`와 같은 방식). 목록이 비면 `NOT IN ()`을 피하려고 어댑터가 없는 id(0) 하나를 넣습니다(`ExcludedIds`).
>   - 추천 탭: 차단 사이인 회원의 글을 뺌. 추천 지도(`query/FeedPlaceQueryAdapter`)는 `user_blocks`를 `NOT EXISTS`로 직접 읽음(6.1)
>   - 팔로잉 탭 · 팔로잉 지도: 차단하면 팔로우가 끊기지만, 혹시 팔로우가 남아도 안 보이게 팔로잉 탭은 팔로우 목록에서 차단 사이인 회원을 빼고, 팔로잉 지도 SQL은 `user_blocks` `NOT EXISTS`를 둠(이중 안전장치)
>   - 프로필 게시물: `Visibility.allows(BLOCKED)`가 모두 false라 빈 목록
>   - 댓글: 차단 사이인 회원의 최상위 댓글은 답글까지 통째로 빠지고(그 댓글의 답글 목록 API는 404 `COMMENT_NOT_FOUND`), 다른 사람 댓글에 단 답글은 목록 · 답글 수에서 빠짐. 남은 답글이 차단 상대 것뿐인 삭제된 댓글은 자리 표시도 남기지 않음. 관리자는 모두 봄
>   - 게시물의 `commentCount`는 사람마다 다르게 세지 않음(#233)
> - 저장 장소 출처(`SourceVisibilitySql`): 차단 사이인 회원의 게시물 · 컬렉션은 출처로 연결하지 않고 refId도 내보내지 않음.
> - 프로필 차단 표시 · 컬렉션 탭 차단은 #278에서 적용(프로필은 `GET /users/{username}` 행, 컬렉션은 `relationOf`로 차단 사이 빈 목록). 차단 목록 화면은 프론트 `/settings/blocks`.
> - DM: 1:1 열기 · 보내기, 그룹 만들기 · 초대, 차단 중 메시지 숨김에 적용했습니다(#256, conversation "차단 확인" 절).

### terms
| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| GET | `/terms/{type}` | `TermsUseCase.getCurrentTerms` (로그인 없이, 시행 중인 버전과 조항) |
| GET | `/me/agreements` | `TermsUseCase.getMyAgreements` |
| PATCH | `/me/agreements` | `TermsUseCase.updateAgreement` (선택 약관만 동의 · 철회) |
| GET | `/me/agreements/pending` | `TermsUseCase.getPendingTerms` (재동의 화면: 지금 동의 받을 약관) |
| POST | `/me/agreements` | `TermsUseCase.agreeToPendingTerms` (재동의 화면의 동의를 한 번에) |
| GET | `/admin/terms` | `AdminTermsQueryUseCase.overview` (관리자. `validAgreed`는 유효 규칙과 같음) |

> **약관 동의 결정**
> - 가입할 때의 동의는 `POST /auth/signup` 안에서 `TermsUseCase.agreeOnSignup`으로 남깁니다(위 auth 표).
> - `user_terms_agreements`는 동의 · 철회 이력이라 (user_id, terms_id)가 UNIQUE가 아닙니다. 대신 **철회하지 않은 동의는 부분 유니크 인덱스 `uk_user_terms_agreements_active`(V8, `WHERE revoked_at IS NULL`)로 하나만** 둡니다. 동의 요청이 동시에 와서 둘 다 서비스의 '동의 중 아님' 확인을 통과해도 기록은 하나입니다.
> - 회원의 동의는 `INSERT … ON CONFLICT DO NOTHING`(native)으로 저장합니다. 유니크 예외를 잡는 방식은 PostgreSQL 트랜잭션이 중단돼 뒤이은 조회가 실패하므로 쓰지 않습니다.
> - 철회는 행을 지우지 않고 `revoked_at`만 채웁니다. 필수 약관은 동의 · 철회 모두 400(해지는 탈퇴로만).
> - 동의 상태의 버전 · 제목은 **동의한 버전**의 것을 함께 보여 줍니다(새 버전에서 제목이 바뀌어도 섞이지 않게).
>
> **새 버전 재동의 결정 (#99)**
> - **버전마다 DB에서 정합니다(`terms.requires_reconsent`, V10).** `true`면 이 버전이 시행된 뒤 이전 버전에 한 동의를 인정하지 않고, `false`면 공지만 하고 이전 동의를 그대로 인정합니다. 예: 개인정보 수집 항목 · 목적이 바뀌면 `true`, 문구 정리는 `false`. 새 버전을 넣는 마이그레이션에서 고릅니다.
>   - 검토한 다른 안: 항상 재동의(오타만 고쳐도 모두에게 동의 화면), 재동의 없음(개인정보 항목이 바뀔 때 다시 동의를 받을 방법이 없음).
> - **유효 규칙(`terms.domain.model.TermsHistory`):** 그 종류에서 가장 최근에 시행된 '재동의 필요' 버전이 기준입니다. 회원이 동의한 버전이 기준과 같거나 그 뒤에 시행된 것이면 유효합니다. 예: 1.0 → 1.1(필요) → 1.2(필요 없음)이면 1.1 · 1.2 동의는 유효, 1.0 동의는 무효. 문구 정리 버전이 나올 때마다 다시 묻지 않으려고 기준을 '지금 버전'이 아니라 '마지막 재동의 필요 버전'으로 둡니다.
> - **관리자 현황(`GET /admin/terms`, common 5.24):** `validAgreed`는 이 규칙으로 센 회원 수입니다. 철회한 동의와 탈퇴한 회원은 빼고, 아직 시행 전인 버전도 목록에 둡니다.
> - **동의 받을 약관(`getPendingTerms`):** 필수 약관은 재동의 필요 버전이 시행됐는데 유효한 동의가 없을 때, 선택 약관은 예전 동의가 남아 있지만 더 이상 유효하지 않을 때(예전에 동의했던 회원에게만 다시 묻기). 재동의 필요 버전이 없는 종류는 동의 기록이 없어도 묻지 않습니다. 그래서 **새 필수 약관 종류를 추가할 때는 `requires_reconsent = true`로 넣어야** 기존 회원에게 동의를 받습니다.
> - **필수 약관 차단:** 동의할 때까지 서비스를 쓸 수 없습니다. 화면뿐 아니라 서버도 막습니다. `auth`의 `TermsConsentFilter`가 인가 단계 뒤에서 로그인한 요청마다 `TermsUseCase.hasPendingRequiredTerms`를 확인하고 403 `TERMS_RECONSENT_REQUIRED`를 줍니다. 열어 둔 요청: `/terms/**` · `/me/agreements/**` · `GET /me` · `POST /me/withdrawal`(탈퇴 신청) · `/auth/**`(로그아웃 · 재발급).
>   - 확인은 요청마다 DB로 합니다(시행된 약관 · 내 동의 조회 두 번). 토큰에 넣으면 새 버전 시행 뒤 최대 15분(Access Token 수명) 동안 막지 못하고, 동의한 뒤 토큰을 다시 발급해야 합니다. 약관 행은 몇 개뿐이라 캐시는 두지 않았습니다.
> - **로그인 직후:** 동의 받을 약관이 있으면 `/feed` 대신 `/terms/consent`로 보냅니다(`OAuth2LoginSuccessHandler`). 선택 약관만 남은 경우에도 한 번 묻습니다.
> - **재동의 저장(`POST /me/agreements {agreedTerms}`):** 가입과 같은 규칙으로 한 트랜잭션에서 처리합니다. 동의 받을 필수 약관이 빠지면 400 `REQUIRED_TERMS_NOT_AGREED`이고 아무것도 저장하지 않습니다. 보낸 종류 중 유효한 동의가 없는 것만 시행 버전으로 기록합니다. 다시 물은 선택 약관을 보내지 않으면 예전 동의를 철회해 다음 로그인부터 묻지 않습니다.
> - 설정의 마케팅 스위치(PATCH)도 같은 규칙입니다. 재동의 필요 버전이 시행된 뒤에는 '동의하지 않음'으로 보이고, 켜면 시행 버전으로 기록합니다.

### media
| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| POST | `/media/presigned` | `MediaUploadUseCase.issueUploadUrl` |
| POST | `/media/{mediaId}/confirm` | `MediaUploadUseCase.confirmUpload` |
| DELETE | `/media/{mediaId}` | `MediaDeleteUseCase.delete` |

**사진 업로드 구현 현황:** 발급(`presigned`) · 확인(`confirm`) · 삭제(`DELETE`, #172)는 구현됨. 저장 장소 사진 정리 스케줄러(#307)와 게시물 사진 정리 스케줄러(#171)는 구현됨(아래). 이미지 처리(`PROCESSED`), 채팅 사진(`MESSAGE` · `GROUP_IMAGE`) · 관리자 장소 사진 정리는 아직 없음.

**업로드 주소 발급 횟수 제한 (#354, `UploadLimit`):** 회원당 최근 10분 30번 · 24시간 200번(용도 합산), 넘으면 429 `UPLOAD_LIMIT_EXCEEDED`. 사진을 지워도 줄지 않게 `media_files`가 아니라 발급 이력 `media_upload_issues`를 셉니다. 회원별 트랜잭션 잠금(`pg_advisory_xact_lock`)으로 동시 요청을 줄 세우고, 24시간이 지난 이력은 그 회원의 다음 발급 때 지웁니다. 관리자 장소 사진 발급은 대상이 아닙니다.

**게시물 사진 정리 (#171, `FeedPhotoCleanupScheduler`):** 저장 장소 사진 정리(아래)와 같은 구조 · 실패 정책입니다.
- **대상:** `purpose = FEED`이고 어느 `feed_photos`에도 붙지 않았고 컬렉션 표지(`collections.cover_media_id`)도 아니고 처리 대기(PENDING) 신고의 증거(`report_media`, #362)도 아니며 만든 지 유예 시간(24시간)이 지난 사진. 업로드 상태는 따지지 않음. 올리고 게시하지 않은 사진, 수정에서 뺀 사진, 게시물 삭제로 `feed_photos`가 CASCADE된 사진, 업로드를 멈췄거나 실패한 사진이 여기에 해당. 게시물 삭제는 feed 코드를 바꾸지 않고 다음 실행에서 정리합니다.
- **시각 · 양:** 매일 04:15(한국 시간, 04:00 작업과 04:30 탈퇴 익명화 사이). 100장씩 id 순, 한 번에 최대 1000장. 설정 `pickong.media.cleanup.feed.{cron, grace, batch-size, max-per-run}`.
- **삭제:** 사진마다 트랜잭션 하나(`OrphanFeedPhotoDeleter`). 행을 잠그고 여전히 게시물 사진이고 연결이 없는지 다시 확인 → 저장소 파일 삭제 → 기록 삭제. 게시물 작성 · 수정의 사진 확인(`ensureAttachable`)도 같은 행을 잠가 동시에 붙이지 못합니다.
- 대상 조회는 `OrphanMediaQueryPort.findOrphanFeedMediaIds`(`MediaUsageQueryAdapter`가 `feed_photos`를 읽는 SQL, 6.1 조회 예외, `uk_feed_photos_media_file` 인덱스 사용). (`FeedPhotoCleanupIntegrationTest`, `FeedPhotoCleanupServiceTest`)
- **범위 밖:** 신고된 게시물의 사진 보존. 게시물을 지우면 연결이 CASCADE로 지워지고 신고 스냅샷도 사진을 저장하지 않아, 어떤 사진이 신고 대상이었는지 알 수 없습니다(별도 이슈).

**저장 장소 사진 정리 (#307, `SavedPlacePhotoCleanupScheduler`):**
- **대상:** `purpose = SAVED_PLACE`이고 어느 `saved_place_photos`에도 붙지 않았으며 만든 지 유예 시간(24시간)이 지난 사진. 업로드 상태는 따지지 않음(확인됨 · 업로드 중 · 실패). 저장 장소 삭제로 연결이 CASCADE된 사진, 올리고 등록하지 않은 사진, 업로드를 멈췄거나 실패한 사진이 여기에 해당. 게시물 · 채팅 사진은 다루지 않음(#171).
- **시각 · 양:** 매일 04:00(한국 시간, 만료 토큰 정리와 같은 시각이지만 예약 작업 스레드에서 차례로 돔). 100장씩 id 순으로 골라 한 번에 최대 1000장, 남은 사진은 다음 날 이어서. 설정 `pickong.media.cleanup.saved-place.{cron, grace, batch-size, max-per-run}`.
- **삭제 순서:** 사진마다 트랜잭션 하나(`OrphanSavedPlacePhotoDeleter`). 행을 잠그고 여전히 저장 장소 사진이고 연결이 없는지 다시 확인 → **저장소 파일 삭제 → 기록 삭제**. 게시물 사진 삭제 API와 달리 파일을 먼저 지웁니다. **실패 정책:** ① 저장소 삭제가 실패하면 롤백으로 기록이 남아 다음 실행에서 다시 시도 ② 저장소 삭제 뒤 기록 삭제 · 커밋이 실패하면 파일은 복구되지 않지만 기록이 남아 다음 실행 대상이 됨. 저장소에 객체가 없어도 `deleteObject`는 성공(S3 호환)이므로 그때 기록을 지워 맞춤 ③ 삭제 중에는 행을 잠가 등록이 기다리고, 커밋되면 404. 기록 삭제 · 커밋이 실패한 뒤에는 붙일 수 있어 깨진 주소가 될 수 있음(연결되면 정리 대상에서 빠짐). 대상은 유예 시간이 지난 미연결 사진이고 이 실패는 드물어, 지금 규모에서는 상태 플래그 · 삭제 큐 없이 감수함. 연결이 없는 사진이라 파일을 먼저 지워도 깨지는 화면이 없고, 저장 장소 사진 삭제 · 바꾸기도 커밋 뒤 이 코드로 바로 지웁니다(파일 삭제가 실패하면 기록이 남아 여기서 다시 지움). 한 장이 실패해도 나머지는 계속하고, 실패한 사진은 같은 실행에서 다시 고르지 않음(id 순으로 이어서 고름).
- 대상 조회는 out-port `OrphanMediaQueryPort`(`MediaUsageQueryAdapter`가 `saved_place_photos`를 읽는 SQL, 6.1 조회 예외). 서버가 한 대라 분산 잠금은 없음(`SchedulingConfig`). (`SavedPlacePhotoCleanupIntegrationTest`, `SavedPlacePhotoCleanupServiceTest`)
- 삭제(#172): 204. 행을 잠그고 읽은 뒤(게시물 연결과 같은 잠금이라 동시에 붙이지 못함) 없는 사진 · 남의 사진 404 `MEDIA_NOT_FOUND`, 게시물 사진(`FEED`)이 아니면 400 `MEDIA_PURPOSE_MISMATCH`, 처리 대기 신고의 증거 사진(#362, `report_media`)이면 지우지 않고 `media_files.owner_deleted_at`만 남긴 뒤 204(응답이 다르면 신고 여부가 드러나므로 지운 것처럼 답함). 값이 있는 사진은 `MediaFile.ensureOwnedBy`에서 404 `MEDIA_NOT_FOUND`라 다시 삭제 · 업로드 확인 · 연결할 수 없음. 기록 · 파일은 신고 처리 뒤 정리 스케줄러가 지움, 게시물에 붙어 있으면 409 `MEDIA_IN_USE`(`query/MediaUsageQueryAdapter`가 `feed_photos`를 읽음, 6.1). 업로드 중 · 실패한 사진도 지울 수 있음. 기록을 지우고 **커밋된 뒤에** 저장소 파일을 지움(파일을 먼저 지우면 롤백 때 기록만 남음). 파일 삭제가 실패해도 응답은 204이고 남은 파일은 정리 스케줄러가 지움
- 흐름: 발급 → 브라우저가 저장소(Supabase Storage, S3 호환 API)에 직접 PUT → 확인. 로그인 필수(비로그인 401). 서버는 파일 내용을 받지 않음
- 발급: 요청 `{contentType, sizeBytes}`, 응답 201 `{mediaId, uploadUrl, uploadHeaders}`. 저장소 설정값이 하나라도 없으면 503 `MEDIA_STORAGE_UNAVAILABLE`이고 기록을 만들지 않음. `image/jpeg` · `image/png` · `image/webp`만, 10MB 이하(`MediaFile.issue`). 그 외 400 `MEDIA_TYPE_NOT_ALLOWED` · `MEDIA_TOO_LARGE`. `media_files`(V21)에 PENDING 저장. 파일 이름은 `feeds/{랜덤 UUID}.{확장자}`이고 회원 id를 넣지 않음
- Presigned PUT URL: 5분(`pickong.media.storage.upload-url-ttl`) 유효하고 `Content-Type` · `Content-Length` · `If-None-Match: *`가 서명에 들어감. 브라우저는 `uploadHeaders`(`Content-Type`, `If-None-Match`)를 그대로 넣어 PUT해야 하고, 빠지거나 다르면 403. Presigned URL은 일회용이 아니어서 `If-None-Match: *`(key에 객체가 없을 때만 저장)로 같은 URL의 두 번째 PUT을 412로 막음(AWS S3 · R2). **Supabase Storage는 이 조건을 무시해서 업로드 주소 유효 시간(5분) 안에는 같은 크기 · 종류로 덮어쓸 수 있음**(2026-12-01 실제 확인). 주소는 올린 본인만 받고, 크기 · 종류는 서명에 묶여 있음. AWS S3로 옮기면 다시 412로 막힘
- 버킷 최대 크기를 넘으면 저장소가 PUT을 413 `EntityTooLarge`로 거부함(Supabase 버킷 설정)
- 확인: 응답 200 `{mediaId, url, contentType, sizeBytes}`. 행을 잠그고 읽은 뒤 저장소에 HEAD로 실제 크기 · 종류를 비교함. 남의 사진 · 없는 사진 404 `MEDIA_NOT_FOUND`, 이미 확인된 사진은 같은 결과(멱등), 저장소에 파일 없음 400 `MEDIA_NOT_UPLOADED`(PENDING 유지), 종류 · 크기가 다르면 FAILED로 커밋하고 저장소 파일을 지운 뒤 400 `MEDIA_FILE_MISMATCH`, 이미 실패한 사진 409 `MEDIA_UPLOAD_FAILED`. **게시물 사진(`FEED`)과 프로필 사진(`PROFILE_IMAGE`, #459, 공개 주소로 바로 열려서)은 파일 내용도 확인(#182):** HEAD의 ETag로 고정한 채 앞부분(JPEG 64KB, 그 밖 32바이트)과 꼬리(JPEG · PNG 12바이트)만 `readRange`로 읽어 형식의 머리 · 끝 표시(`ImageFileSignature`, 관리자 업로드와 같음)와 가로 · 세로(`ImageDimensions`)를 봄. 형식이 아니거나 JPEG 앞 64KB 안에 SOF가 없으면 400 `MEDIA_FILE_MISMATCH`, 긴 변 4096px 초과면 400 `MEDIA_IMAGE_TOO_LARGE`(둘 다 FAILED + 파일 삭제). ETag가 없으면 503 `MEDIA_STORAGE_UNAVAILABLE`, 그 사이 파일이 없어지면 400 `MEDIA_NOT_UPLOADED`(둘 다 PENDING 유지). 사진을 디코딩하지 않고, 채팅 · 저장 장소 사진은 종류 · 크기만 봄 저장소 삭제가 실패해도 FAILED는 커밋하고 경고 로그만 남김(남은 파일은 정리 스케줄러 대상)
- 게시물 연결(#212): `POST /feeds` · `PUT /feeds/{feedId}`의 `photos[].mediaFileId`(최대 10장, null 항목 불가. 예전 `mediaFileIds`도 받음). 순서: 중복 400 `FEED_PHOTO_DUPLICATED` → media의 `MediaAttachmentUseCase.ensureAttachable`(사진 행을 id 순서로 잠그고, 없는 사진 · 남의 사진 404 `MEDIA_NOT_FOUND`, 실패 409 `MEDIA_UPLOAD_FAILED`, 확인 전 400 `MEDIA_NOT_UPLOADED`) → 다른 게시물에서 쓰는 사진 409 `FEED_PHOTO_IN_USE`(수정 중인 게시물의 사진은 허용). 수정은 본인 글 확인(403) 뒤에 사진을 확인함
- 사진별 장소(#214): `photos[].placeId`(장소 공개 id, 없으면 null). 사진 확인 뒤 place의 `PlaceLinkUseCase.resolveLinkable`로 공개 id → 내부 id(삭제 안 됨 + 공개이거나 본인 장소, 하나라도 아니면 404 `PLACE_NOT_FOUND`). `feed_photos.place_id`에 사진마다 저장하고, `feed_places`에는 그 장소들을 중복 없이 같이 저장해 지도 · 장소 저장 · 응답의 게시물 장소가 그대로 읽음(V38에서 두 컬럼 모두 `places` FK). 응답 `photos[].placeId`는 게시물 장소와 같은 기준으로 볼 수 없는 장소면 null
  - 사진 한 장은 게시물 하나에만 연결함. 같은 파일을 두 게시물이 쓰면 한쪽을 지울 때 다른 쪽 사진이 깨지기 때문. V25가 `feed_photos.media_file_id`에 `media_files` FK(`RESTRICT`)와 UNIQUE를 걸어 동시 요청도 DB가 막음
  - V25는 제약을 걸기 전에 예전 코드(검사 없음)로 들어갈 수 있었던 연결을 정리함: 없는 사진 → 게시물 작성자와 사진 주인이 다른 연결 → 확인 전 · 실패 사진 → 남은 중복은 먼저 연결한 것만. 중복 정리를 맨 뒤에 둬야 잘못된 '먼저 연결' 때문에 정상 연결이 지워지지 않음. 연결 행만 지우고 사진 기록은 남김 (`FeedPhotosMediaFkMigrationTest`)
  - 잠금은 게시물 저장까지 유지해야 해서 `ensureAttachable`은 부르는 쪽 트랜잭션이 필수(`MANDATORY`)
- 게시물 항목(#308): 게시물은 **사진 · 텍스트 항목을 순서대로 나열**하고, 장소는 항목마다 붙이는 속성임(장소로 항목을 묶지 않음)
  - 요청 `items[{type: PHOTO|NOTE, mediaFileId, placeId, caption, text}]` + `splitContent`. 예전 `photos` · `mediaFileIds`도 사진 항목으로 받고, 셋을 함께 보내면 400
  - 사진(`feed_photos`): 사진 1장 + 장소 0~1개 + 한마디 `caption`(V49). 텍스트(`feed_notes`, V49): 사진 자리에 보이는 글(필수) + 장소 0~1개
  - 순서: 사진 · 텍스트가 `sort_order` 번호 하나를 나눠 씀(사진끼리 순서는 그대로라 사진만 읽는 조회는 바뀌지 않음). `feed_places`는 사진 · 텍스트 장소를 처음 나온 순서대로 중복 없이
  - 규칙(`Feed.replaceItems`): 사진 10장 · 텍스트 10개 따로 셈(400 `FEED_PHOTO_LIMIT_EXCEEDED` · `FEED_NOTE_LIMIT_EXCEEDED`), 텍스트 글 필수(400 `FEED_NOTE_CONTENT_REQUIRED`), 한마디 · 텍스트 500자(400 `FEED_ITEM_TEXT_TOO_LONG`)
  - 본문 나누기 끔: 게시물 본문 필수(400 `INVALID_INPUT`), 한마디는 400 `FEED_PHOTO_CAPTION_NOT_ALLOWED`. 켬: 게시물 본문 선택(비면 null), 한마디 선택. 다만 게시물 본문 · 한마디 · 텍스트 중 글이 하나도 없으면 400 `FEED_TEXT_REQUIRED`
  - 응답: `items[{type, url, placeId, caption, text, mediaFileId}]`(항목 순서), `splitContent`, `photos[].caption` · `photos[].mediaFileId`(사진만 보는 화면용). `mediaFileId`는 **작성자 본인이 볼 때만** 값이고 남 · 비로그인은 null(수정할 때 남길 사진을 다시 보내려고, #327). 텍스트 장소는 사진별 장소와 같은 기준으로 볼 수 없으면 null
- 게시물 사진의 형식 · 가로세로 확인은 위 확인 단계에서 함(#182). 서버 디코딩 · EXIF 제거 · 업로드용 / 최종 key 분리는 하지 않음: 프론트가 모든 사진을 canvas로 다시 그려 EXIF(GPS)를 지우고, 앱을 거치지 않은 업로드는 올린 사람 본인 사진이라 위험이 작음. EXIF 장소 추천을 만들면 다시 그리기 **전에** 브라우저에서 원본을 읽음
- 설정: `STORAGE_ENDPOINT` · `STORAGE_REGION` · `STORAGE_ACCESS_KEY_ID` · `STORAGE_SECRET_ACCESS_KEY` · `STORAGE_PUBLIC_BASE_URL`, 버킷 이름 `STORAGE_PUBLIC_BUCKET` · `STORAGE_FEED_BUCKET` · `STORAGE_DM_BUCKET`(기본 `public-images` · `feed-images` · `dm-images`, `backend/.env.example`). 값이 없어도 앱은 시작하고 업로드 API만 503. 저장소 어댑터(`adapter/out/external/storage/S3StorageAdapter`)는 S3 호환 API만 써서 Supabase → AWS S3 이전은 설정값만 바꿈(주소에 경로가 있어도 됨: Supabase `/storage/v1/s3`). Supabase는 CORS를 모든 출처에 열어 둠
- 공개 방식은 8.7 #5 참고

**공개 · 비공개 사진 (#230 · #231, common 5.10):** 볼 수 있는 사람이 정해진 사진(게시물 · 채팅 · 그룹 대표 사진 · 저장 장소 사진)은 공개 주소가 없는 버킷에 두고, 누구나 보는 사진(관리자 장소)만 공개 버킷에 둡니다.
- **용도 `purpose`:** 발급 요청의 `purpose`는 `FEED`(기본) · `MESSAGE` · `GROUP_IMAGE`(그룹 대표 사진, V45) · `SAVED_PLACE`(저장 장소 사진, #292 · V48: 게시물 버킷의 `saved-places/`, 응답은 게시물 사진처럼 서명 주소) · `PROFILE_IMAGE`(프로필 사진, #459 · `V202612061200`: 공개 버킷의 `profiles/`, 확인 응답의 `url`이 공개 주소). `media_files.purpose`(V28)에 저장합니다. 용도마다 공개 여부와 파일 이름 앞부분이 정해지고(`MediaPurpose`), 버킷 · 공개 주소 · 서명 시간은 버킷마다 설정합니다(`pickong.media.storage.public-images` · `.feed-images` · `.dm-images`, 용도 → 버킷은 `StorageProperties.store`).
  | 용도 | 공개 여부 | 버킷 (환경변수) | 파일 이름 | 서명 주소 유효 시간 |
  | --- | --- | --- | --- | --- |
  | `FEED` | 비공개 | `feed-images` (`STORAGE_FEED_BUCKET`) | `feeds/…` | 1시간 (30분 단위로 맞춤) |
  | `MESSAGE` | 비공개 | `dm-images` (`STORAGE_DM_BUCKET`) | `messages/…` | 10분 |
  | `GROUP_IMAGE` | 비공개 | `dm-images` (채팅 사진과 같은 버킷) | `group-images/…` | 10분 |
  | `SAVED_PLACE` | 비공개 | `feed-images` (게시물 사진과 같은 버킷) | `saved-places/…` | 1시간 (30분 단위로 맞춤, `savedPlacePhotoUrls`) |
  | `ADMIN_PLACE_IMAGE` | 공개 | `public-images` (`STORAGE_PUBLIC_BUCKET` + `STORAGE_PUBLIC_BASE_URL`) | `admin-places/…` | 없음 (공개 주소 저장) |
  | `PROFILE_IMAGE` | 공개 | `public-images` (관리자 장소 사진과 같은 버킷) | `profiles/…` | 없음 (공개 주소를 `users.profile_image_url`에 저장, #459) |
  - 저장소 out-port(`ObjectStoragePort`)는 모든 메서드가 용도를 받습니다. 그래서 용도마다 다른 버킷에 섞이지 않습니다. 버킷이 Public이면 서명된 주소에 보이는 파일 이름으로 영구히 열리므로, **비공개 버킷은 Supabase에서 Public을 켜지 않습니다.**
- 확인(`confirm`)은 그 용도의 버킷에 HEAD로 확인합니다. 비공개 사진은 `url`을 채우지 않습니다(응답 `url: null`). 그 용도의 버킷 설정이 없으면 그 용도 발급만 503 `MEDIA_STORAGE_UNAVAILABLE`(공개 용도는 공개 주소까지 필요)
  - 저장소 요청(HEAD, 게시물 사진의 Range GET)은 트랜잭션 밖에서 하고, 행 잠금과 상태 다시 확인, 상태 전환만 짧은 트랜잭션으로 묶습니다(#363, 관리자 장소 사진 확인과 같은 구조). 저장소가 느려도 게시물 작성(`ensureAttachable`)과 정리 스케줄러가 그 사진 행을 기다리지 않습니다. 같은 사진의 확인 요청이 동시에 오면 먼저 끝난 쪽 결과를 유지하고, FAILED는 커밋한 뒤 저장소 파일을 지웁니다
- **연결 확인:** `MediaAttachmentUseCase`의 게시물용 `ensureAttachable`은 `FEED`, 메시지용 `ensureAttachableToMessage`는 `MESSAGE`, 그룹 대표 사진용 `ensureAttachableToGroupImage`는 `GROUP_IMAGE`, 저장 장소용 `ensureAttachableToSavedPlace`는 `SAVED_PLACE`, 프로필용 `ensureAttachableToProfileImage`(#459, 공개 주소를 돌려줌)는 `PROFILE_IMAGE`만 받고 다르면 400 `MEDIA_PURPOSE_MISMATCH`(공개 게시물에 비공개 사진이 붙어 깨지거나, 채팅에 공개 사진이 붙어 주소로 열리는 것을 막음). 소유자 · 상태 확인 순서는 위와 같음
- **보기:** `MediaDownloadUseCase.privateDownloadUrl(mediaId)`가 그 사진 용도의 버킷 · 유효 시간으로 Presigned GET 주소를 만듭니다(채팅 10분, `pickong.media.storage.dm-images.download-url-ttl`). 저장소를 부르지 않고 서명만 계산합니다. **볼 권한은 부르는 모듈이 먼저 확인합니다**(채팅은 conversation이 참여자 · 메시지 볼 수 있는지 확인 후). media는 권한을 모릅니다
- 피드 사진 서명 주소(#231): 게시물 응답(`FeedViewService`)은 `storage_key`를 읽어 `MediaDownloadUseCase.feedPhotoUrls`로 한 번에 서명합니다(서명 시각을 30분 단위로 맞춰 같은 30분 안에는 같은 주소 → 브라우저 캐시, 1시간 유효. S3Presigner는 항상 지금 시각이라 서명기에 시각을 넘기는 `ObjectStoragePort.createDownloadUrl(용도, key, 서명 시각)`을 씀). Supabase 전환(2026-12-01)으로 `FEED`는 비공개(새 사진은 공개 주소를 저장하지 않음), 관리자 장소 사진은 `public-images`로 나눴습니다.
- 게시물 대표 사진(`GET /feeds/{feedId}/cover`, `FeedCoverUseCase`): 상세와 같은 공개 범위 검사(`FeedUseCase.getFeed`) → 첫 사진의 서명 주소(`feedPhotoUrls`)로 302 + `Cache-Control: private, max-age=1500`(서명 주소는 받는 순간 최소 30분 남음). 바뀌지 않는 주소라 채팅의 게시물 카드처럼 오래 남는 곳에 씁니다. 볼 수 없으면 상세와 같은 오류, 사진이 없으면 404 `FEED_PHOTO_NOT_FOUND`. 비로그인도 전체 공개 글이면 열림(SecurityConfig `GET /feeds/*/cover` 허용)

### place
| 메서드 | 경로 | 입력 포트 · 메서드 | 비고 |
| --- | --- | --- | --- |
| POST | `/place-submissions` | `PlaceSubmissionUseCase.submit` | 구현됨 (#311). 본인 소유의 활성 CUSTOM · PRIVATE 장소를 `sourcePlaceId`로 제보. 201 `PENDING`. [공통 API 계약](common_blueprint.md#회원-장소-제보-311) 참고 |
| GET | `/admin/place-submissions` | `PlaceSubmissionUseCase.list` | 구현됨. 배열 전체. `page` · `size` · `totalCount` 없음. 검색 · 집계 · 정렬은 화면 |
| GET | `/admin/place-submissions/{id}` | `PlaceSubmissionUseCase.get` | 구현됨. `{id}`는 DB id 문자열. 승인된 `placeId`는 장소 `public_id` |
| POST | `/admin/place-submissions/{id}/approve` | `PlaceSubmissionUseCase.approve` | 구현됨. 본문 없음. 심사자 id는 인증된 관리자 주체 |
| POST | `/admin/place-submissions/{id}/reject` | `PlaceSubmissionUseCase.reject` | 구현됨. 본문 `{ "reason" }`. 공백만 있으면 거절 |
| GET | `/me/pin-colors` | `PinColorUseCase.get` | 구현됨. 로그인한 회원의 핀 색 설정 전체 `{ saved, system }`. 저장하지 않은 항목은 기본 색. 아래 '핀 색 설정' 참고 |
| PUT | `/me/pin-colors` | `PinColorUseCase.update` | 구현됨. 보낸 쪽(`saved` · `system`)만 바꾸고 전체 설정을 돌려줌. 잘못된 값은 400 `INVALID_PIN_COLORS` |
| GET | `/me/map-categories` | `MapCategoryUseCase.get` | 구현됨(#295). 보이는 카테고리를 칩 순서대로 `{ categories: [...] }`. 저장 전에는 기본값. 아래 '지도 카테고리 칩 설정' 참고 |
| PUT | `/me/map-categories` | `MapCategoryUseCase.replace` | 구현됨(#296). 본문 `{ categories: [...] }`(보일 카테고리를 칩 순서대로, 빈 목록이면 모두 숨김)로 설정 전체를 바꾸고 GET과 같은 응답. 잘못된 값은 400 `INVALID_MAP_CATEGORIES` |
| GET | `/places?bbox=&category=&cluster=&system=&excludeSaved=&zoom=` | `PlaceQueryUseCase.findMap` / `findInBounds` | 구현됨. `places` 행만. bbox(서경,남위,동경,북위)는 필수이고, 없으면 400. 대기 · 반려 제보는 없음. 응답은 `{ places, clusters }`. 아래 '지도 장소 묶기' 참고 |
| GET | `/places/representatives?bbox=&zoom=&category=` | `RepresentativePlaceUseCase.findRepresentatives` | 구현됨(`RepresentativePlaceController`, common 5.32). 로그인 필수. 격자 칸마다 SYSTEM 대표 후보 최대 5곳. bbox · zoom이 없거나 틀리면 400 `INVALID_INPUT`. 아래 '지도 대표 장소' 참고 |
| POST | `/places` | `CustomPlaceUseCase.create` | 구현됨 (#312). 컨트롤러는 savedplace의 `MyPlaceController`(내 지도 저장과 한 트랜잭션, 아래 savedplace 표). place는 CUSTOM · 만든 사람 · 항상 PRIVATE 장소만 만듦. 제보 접수가 아님 |
| GET | `/me/places` | `CustomPlaceUseCase.listMine` | 구현됨 (#506, `MyCustomPlaceController`). 직접 등록한 장소 목록: `owner_id` = 나 · CUSTOM · `deleted_at IS NULL`, 최신순(`created_at DESC, id DESC`). 복제본(#509) 포함, SYSTEM · 남의 장소 · 삭제된 장소 제외. 응답은 프론트 `PlaceDto` 배열(`isCustom` true, `businessHours` null). places 테이블만 읽어 JOIN 없음 (`MyCustomPlaceControllerIntegrationTest`) |
| PATCH | `/places/{placeId}` | `CustomPlaceUseCase.update` | 구현됨 (#507, `MyCustomPlaceController`). 직접 등록한 장소 수정: 본문 `{ name?, category?, description? }` 중 보낸 값만 등록과 같은 규칙 · 오류 코드로 검사해 바꾸고 200 `PlaceDto`. 설명은 빈 문자열이면 지움. 공개 범위는 받지 않음(항상 PRIVATE). `owner_id` = 나 · CUSTOM · `deleted_at IS NULL`인 행을 `FOR UPDATE`로 잠가 읽고, 없으면(남의 장소 · SYSTEM · 삭제됨 · 없는 id · 형식이 틀린 id) 404 `PLACE_NOT_FOUND`. GET 상세(savedplace `MemberPlaceDetailController`)와 경로가 같고 메서드만 다름 (`MyCustomPlaceControllerIntegrationTest`) |
| DELETE | `/places/{placeId}` | `CustomPlaceUseCase.delete` | 구현됨 (#508). 컨트롤러는 savedplace의 `MyPlaceController`(내 저장 장소 삭제와 한 트랜잭션, 아래 savedplace 표). place는 수정과 같이 내 CUSTOM 장소를 `FOR UPDATE`로 잠가 읽고(없으면 404 `PLACE_NOT_FOUND`), `CustomPlaceDeletingEvent`를 발행해 feed · plan이 게시물 · 일정에서 이 장소를 빼게 한 뒤 소프트 삭제(`deleted_at`). 부르는 쪽 트랜잭션에서만 실행(`MANDATORY`) |
| GET | `/places/{placeId}` | `PublicPlaceDetailUseCase.getVisibleTo` | 구현됨. 컨트롤러는 savedplace의 `MemberPlaceDetailController`(아래 savedplace 표). place는 활성 공개 장소와 보는 회원이 만든 비공개 장소(#312)의 사진 · 영업시간을 제공 |
| GET | `/places/{placeId}/summary` | `PlaceQueryUseCase.getSummary` | 이후 설계. 클래스 없음 |
| GET | `/places/search` | `MapPlaceSearchUseCase.search` | 구현됨(유스케이스 #366, HTTP #430, `MapPlaceSearchController`). 지도 장소 검색(common 5.20). 로그인 필수, `q` · 선택 `lat` · `lng`(둘 다 있을 때만 거리 정렬, 틀리면 400 `INVALID_INPUT`) · 선택 `address` · `bbox`(복합건물 범위 #264, 함께 보냄. 틀리거나 `lat` · `lng`와 함께 오면 400 `INVALID_INPUT`), 응답은 프론트 `PlaceDto` 배열(`isCustom` = 출처 `CUSTOM`, `businessHours` null), 최대 20곳(`MAX_RESULTS`, #432에서 8곳 → #521에서 되돌림). 검색어가 한글 자음 한 글자뿐이면(`HangulQueryPolicy.isSingleInitialConsonant`, 겹자음 제외) 조회하지 않고 빈 목록(#432). 고정 경로라 savedplace의 `GET /places/{placeId}`보다 먼저 선택됨 (`MapPlaceSearchControllerIntegrationTest`). 링크 가져오기의 `PlaceSearchUseCase`와 별개 |
| GET | `/addresses/search` | `AddressSearchUseCase.search` | 구현됨 (#629, `AddressSearchController`). 주소로 위치 찾기(common 5.31). 행정안전부 도로명주소 검색 API(`AddressDirectoryPort` → `adapter/out/external/juso/JusoAddressAdapter`), 최대 10건 + `totalCount`. 검색어 정리 · 2자 미만 빈 결과는 서비스. 승인키는 링크 가져오기와 같은 `JUSO_SEARCH_API_KEY` · `JUSO_COORD_API_KEY`(설정 `pickong.place.address-search.juso.*`), 없으면 503 |
| GET | `/addresses/{addressId}/location` | `AddressSearchUseCase.locate` | 구현됨 (#629). `addressId` = `행정구역코드-도로명코드-지하여부-본번-부번`을 좌표제공 API에 넘기고 UTM-K → WGS84는 PostGIS(`UtmkConverter`). 호출 사이 500ms 간격(5초 10번 제한)은 승인키 값을 키로 한 common `CallSpacer`로 지켜, 같은 키를 쓰는 placeimport의 `JusoGeocodeAdapter`와 간격을 함께 씀(한도가 승인키마다 걸릴 수 있어서, 한 서버 프로세스 안). 좌표 변환 DB 오류(`DataAccessException`)도 503 `ADDRESS_SEARCH_UNAVAILABLE`. API 호출 코드는 placeimport와 따로(합치기는 후속) |

**지도 장소 묶기:** `bbox`가 있으면 혼자 있는 장소는 `places`, 묶은 장소는 `clusters`(`lat` · `lng` · `count` · `bounds`)로 나눠 돌려줍니다. 범위 안의 서로 다른 좌표가 200개 이하면 같은 좌표끼리만 묶고, 넘으면 격자로 묶습니다(칸 크기는 `MapGridPolicy`). 단, `system=true`(SYSTEM 장소)는 개수와 관계없이 **항상 격자로** 묶습니다. 밀도가 중간인 곳도 겹치는 만큼만 묶이고, 한 칸에 한 곳뿐이면 장소로 돌려줍니다(#255). 내 지도는 GL 줌 12~16에서 이 묶음 대신 대표 장소(아래)를 쓰고, 17 이상에서는 묶지 않은 목록(`cluster=false`)을 씁니다. 지도마다 줌 값이 뜻하는 범위가 달라, 묶을지 말지는 줌이 아니라 좌표 수로 정합니다. 묶는 **칸 크기**는 `zoom`(512px 타일 기준 정수, 11~21)을 받으면 줌으로 정하고(`2^(6-zoom)`도, 정수 줌에서 약 91px), 범위에 걸친 칸은 범위 밖 부분까지 전부 셉니다(`MapCells`, 한 변이 최대 두 칸 넓어짐). 같은 칸은 어디서 보든 개수와 위치가 같아 지도를 옮겨도 묶음이 유지됩니다. 묶음 위치는 읽는 순서에 따라 끝자리가 달라지지 않게 소수 일곱째 자리로 맞춥니다. `zoom`이 없거나 범위가 그 줌의 화면보다 훨씬 넓으면(긴 변 64칸 초과) 범위로 칸 크기를 정하고 범위 안만 셉니다. `category`를 주면 그 카테고리만 셉니다. `cluster=false`는 묶지 않은 목록(이름순, 최대 500곳)이고 `clusters`는 비어 있습니다. `system=true`면 출처(`source_type`)가 `SYSTEM`인 장소만, `system=false`면 `SYSTEM`이 아닌 장소만 읽고, 없으면 전체입니다(내 지도는 지도 표시 범위가 `ALL`일 때만 `system=true`로 SYSTEM 장소를 조회하고, `SYSTEM`이 아닌 장소는 이 API로 그리지 않습니다. 게시물 장소는 `GET /feeds/places/in-bounds`, #300). `bbox`가 없으면 전체 장소를 한 번에 돌려주지 않도록 400(`INVALID_INPUT`)이고, 가로나 세로 한 변이 16km를 넘으면 400(`BOUNDS_TOO_LARGE`)입니다(`MapBoundsPolicy` → common `BoundingBox`, `/feeds/places/in-bounds`와 같은 규칙. 프론트는 15km를 넘으면 요청하지 않고, 범위를 바깥쪽으로 약 100m씩 넓혀 보내므로 여유를 둡니다). 범위 조회는 `places`의 `location::geometry` GiST 인덱스(V18)를 씁니다. 묶음 개수에는 회원이 이미 저장한 장소도 포함되고, `excludeSaved=true`면 뺍니다(savedplace의 `saved_places`를 읽기 전용 SQL로 봄, 6.1). 16km 제한은 칸으로 넓히기 전의 요청 범위에 적용합니다. 수정 전후 측정은 `backend/scripts/map-eval`에 있습니다. SQL은 `PlaceMapQueryAdapter`에 있습니다.

**지도 대표 장소:** `RepresentativePlaceService`가 묶기와 같은 칸(`MapGridPolicy` · `MapCells`)을 정하고, `RepresentativePlaceQueryAdapter`가 칸마다 `ROW_NUMBER`로 후보를 고릅니다. 고르는 순서는 `RepresentativeRanking`(domain)에 있고 두 단계를 구분합니다: ① 업무 등급(카테고리 → 숫자, 지금은 정하지 않아 모두 1) ② 같은 등급 안의 고정 순서(`public_id`, 인기 아님). 칸마다 후보 수(5)도 여기서 정합니다. 읽는 장소가 수만 곳일 수 있어, 좌표 변환은 장소마다 한 번만 하고(`OFFSET 0`), 세로 칸 번호는 로그 계산 대신 미리 계산한 칸 경계 위도(`MapCells.rowEdgeLatitudes`)와 `width_bucket`으로 구합니다. 경계 배열은 `double[]` 그대로 바인딩합니다(문자열로 보내면 장소마다 다시 변환해 크게 느려짐). 측정은 `backend/scripts/map-eval/README.md`에 있습니다.

**이름으로 장소 찾기 (#333):** `PlaceSearchUseCase.searchByName(name, limit)`은 공백을 빼고 소문자로 바꾼 이름이 서로 포함되는 공개 · 삭제되지 않은 장소를 돌려줍니다(이름이 같은 곳 먼저, 그다음 이름 길이가 가까운 순, 2자 미만이면 빈 목록). 링크 가져오기의 매칭(5.3.4) 전용입니다. 지도 장소 검색(`/places/search`)은 규칙(개수 · 오타 · 초성 · 거리)이 달라 `MapPlaceSearchUseCase`로 따로 둡니다(#365). `searchByRoadAddress(roadAddress, limit)`는 도로명주소가 글자까지 같은 공개 장소(최대 300곳)이고 역시 링크 가져오기 전용입니다. SQL은 `PlaceSearchQueryAdapter`입니다. 이름은 이미 있는 GIN 인덱스 두 개로 찾습니다. 장소 이름이 검색어를 포함하는 쪽은 `name_jamo LIKE`로 고른 뒤 `strpos`로 다시 확인하고(한글 두 글자도 자모로는 3자 이상이라 인덱스를 씀), 검색어가 장소 이름을 포함하는 쪽은 검색어의 부분 문자열 목록과 같은지 봅니다(`ix_places_name_compact_trgm`). 인덱스가 더 느린 검색어는 같은 조건으로 표 전체를 훑습니다(결과는 같음): 50자 초과(부분 문자열이 길이의 제곱으로 늚), 영문 · 숫자 두 글자와 부호가 이어진 이름(`co.,ltd`, trigram을 못 만드는 조각마다 인덱스 전체를 읽음). 주소는 Hash 인덱스 `ix_places_address_hash`를 씁니다. 같은 값 비교에만 쓰이므로 앞부분 일치 · 정렬 · `btrim(address)` 비교(지도 검색의 건물 범위)에는 쓰이지 않습니다.

**지도 장소 검색 (#366):** `MapPlaceSearchUseCase.search(viewerId, query, center, building)`는 장소 이름으로 최대 20곳을 찾습니다. HTTP는 `GET /places/search`(#430)입니다. `building`(`BuildingScope`: 주소 + 영역, #264)이 있으면 주소가 같고(`btrim`) 영역 안(경계 포함)의 장소만 찾습니다. 건물은 사용자가 지도에서 본 건물이라, 프론트가 시트 장소들을 꼭 맞게 감싼 영역을 보내고 서버는 넓히지 않습니다(common 5.20). 어댑터는 `ix_places_location_geom`(GiST)을 쓰는 `location::geometry && ST_MakeEnvelope(…)`로 거릅니다. 범위가 없으면 이 조건을 SQL에서 빼서 지도 검색의 쿼리 계획은 그대로입니다. 검색어의 앞뒤 공백을 빼고, 비어 있으면 빈 목록입니다. 삭제되지 않은 공개 장소와 보는 회원이 만든 비공개 장소만 나옵니다(`viewerId`가 없으면 공개만). 역(`STATION`)은 검색어에 "역"이 있을 때만 넣습니다. 정렬은 완전 일치 > 앞부분 일치 > 포함 > 유사도입니다. `center`가 있으면(지도 검색) 가까운 곳이 먼저입니다(#521): 거리를 1km(`NEAR_BUCKET_METERS`) 단위로 묶어 일치 단계보다 먼저 보고, 같은 묶음 안에서 일치 단계 → 거리 순입니다. 오타로만 걸린 곳과 받침을 옮긴 값으로만 걸린 곳은 가까워도 뒤입니다. 일치 단계는 `matched` CTE에서 한 번 계산하고, 정렬만 `ORDER_BY_MATCH` · `ORDER_BY_NEAR`로 나눕니다. 거리는 묶음과 묶음 안 정렬에 두 번 쓰므로 `LATERAL (… OFFSET 0)`로 행마다 한 번만 계산합니다(풀리면 `ST_Distance`가 두 번 불려 `ㅅㅌ` 검색이 47ms → 128ms, 로컬 3.6만 곳 측정). 바꾼 뒤 로컬 측정(중앙값)은 이전과 같은 수준입니다: `카페` 49→47ms, `ㅅㅌ` 59→56ms, `국밥` · `스타벅스` 1–2ms. 오타는 `word_similarity`(검색어와 이름 안에서 가장 비슷한 부분의 유사도)로 보고 기준값은 `pg_trgm` 기본값 0.6입니다. 장소 이름에는 지점명이 붙어(`스타벅스강남R`) 이름 전체를 비교하는 `similarity`로는 오타가 거의 걸리지 않기 때문입니다. `V202612040923__add_place_name_search.sql`이 `pg_trgm`과 `name_jamo`(`place_name_jamo` = `normalize(lower(name), NFKD)`에서 공백을 지운 값. 이름은 대부분 붙여 쓰고 검색어는 띄어 쓰므로) · `name_choseong`(그 값에서 중성 · 종성을 지움) 생성 컬럼을 만듭니다. 함수 안에서 다른 함수는 `public.`을 붙여 부릅니다(`search_path`가 빈 `pg_restore` 세션에서도 계산되도록). `lower()`는 STABLE이라 생성 컬럼에 바로 쓰지 못하고, 같은 식을 IMMUTABLE 함수로 감쌌습니다. 검색어도 그 함수로 정규화합니다. 초성만 있는 검색어(`ㅅㅌㅂㅅ`)는 `name_choseong`과 비교하고(검색어에 한글 초성이 하나 이상 있을 때만. 초성 함수는 한글 밖의 글자를 그대로 두므로, 이 확인이 없으면 영문 · 숫자만 친 검색어도 초성 검색이 됨, #429), 겹자음 한 글자(`ㅄ`)는 자음 두 개로 풀어 비교합니다. 입력 도중 다음 글자의 첫 자음이 받침으로 붙은 검색어(`블룹`)는 그 받침을 옮긴 값(`블루ㅂ`)으로도 앞부분 · 포함 일치를 봅니다(겹받침은 뒤 자음만). 초성 · 받침을 옮긴 값으로 이름 전체가 같으면 완전 일치(0단계)입니다(`ㅅㅌㅂㅅ` → `스타벅스`가 `스타벅스강남R`보다 먼저, #429). 같은 단계 안에서는 원래 검색어로 일치한 곳이 먼저입니다(`수선` → `보리수선릉점`이 `수서난원`보다 먼저). 이 두 가지는 공유 커널의 `HangulQueryPolicy`(순수 함수, 4.5)이고, 컬렉션 검색도 같은 정책을 씁니다(#410). SQL은 `MapPlaceSearchQueryAdapter`이고, 찾는 조건은 인덱스를 쓰는 연산자(`LIKE` · `<%`)로만 씁니다(아래 "검색 인덱스 (#370)"). 자모 3자 미만 검색어는 오타 조건을 보지 않습니다(인덱스를 못 쓰고, 0.6을 넘는 이름은 어차피 포함 일치로 걸림). 거리 정렬은 구면 거리(`ST_Distance(…, false)`)입니다. 회전타원체 계산은 프로세스마다 처음 한 번 준비에 약 100ms가 들고 병렬 작업자는 매번 새 프로세스라, 검색마다 그 비용을 냈습니다(#370). 검색엔진으로 바꿀 때는 `MapPlaceSearchPort` 어댑터만 바꿉니다.

**상가 정보 적재 (#455):** SYSTEM 장소는 저장소 루트의 소상공인시장진흥공단 상가(상권)정보 CSV를 `backend/scripts/store-places/load.sh`로 넣습니다. 마이그레이션이 아니라 DB마다 손으로 한 번 실행하는 스크립트입니다(배포 때 자동으로 돌지 않음, 실행 방법은 README '운영 배포').
- 순서: `prepare.sql`(임시 테이블 `store_rows` · 변환표 `store_category_codes`) → 파일마다 `\copy store_rows FROM STDIN` → `apply.sql`. 전부 한 세션 · 한 트랜잭션이라 중간에 실패하면 아무것도 바뀌지 않습니다. 헤더가 상가(상권)정보 CSV와 정확히 같은 파일만 받습니다(열 순서가 다르면 값이 다른 열에 들어가므로).
- 변환: 카테고리는 `place_category_mapping.md` 3~6장(소분류코드 100개, SHOP은 편의점 · 약국 포함 소매 60개 전부)이고 표에 없는 코드는 넣지 않습니다. 이름은 `상호명 지점명`, 주소는 도로명(없으면 지번), 지역(`region`)은 스크립트가 넣지 않고 트리거 `trg_places_region`이 좌표로 시군구 이름('서울특별시 성동구')을 채웁니다(아래 '추천 탭 지역 필터'와 같은 형식), 설명은 업종 소분류명입니다. 상가업소번호 · 상호명이 없거나 좌표가 대한민국 범위(위도 33~39, 경도 124~132) 밖이면 넣지 않습니다. `SYSTEM` · `PUBLIC` · 소유자 없음으로 만듭니다.
- 중복 방지: 넣은 상가마다 `place_external_refs`(V202612051500)에 `provider = 'SBIZ'`, `external_id = 상가업소번호`를 남기고 (provider, external_id)는 UNIQUE입니다. 다시 실행하면 이미 넣은 상가는 건너뛰고, 넣은 장소의 이름 · 주소는 고치지 않습니다(동기화는 8.2 #2 `last_synced_at`과 함께 이후 결정). 지운 장소(`deleted_at`)도 외부 참조가 남아 다시 들어오지 않습니다.
- 규모: 서울 CSV 95,813행 → 34,090곳, 대전 CSV 23,052행 → 22,369곳(2026-12-05). 두 파일을 한 번에 넣는 데 로컬에서 약 34초(arm Mac, 지역 트리거가 행마다 시군구를 계산하는 상태, 2026-12-06), 다시 실행하면 약 3초(0곳 추가)였습니다. 넣은 장소는 모두 시군구 지역이 채워집니다(NULL 0건).
- 테스트: `StorePlaceLoadScriptTest`가 변환표 문서와 `prepare.sql`의 코드가 같은지, 변환 · 제외 규칙, 다시 실행해도 중복이 없는지 확인합니다.

**핀 색 설정:** 내 지도의 저장 핀은 방문 상태(`WANT_TO_GO` · `VISITED`)별로 저장 핀 팔레트(`SavedPinColor`), SYSTEM 장소의 카테고리 핀은 카테고리별로 카테고리 핀 팔레트(`SystemPinColor`)에서 색을 고릅니다(이슈 #244 · #246). 규칙은 도메인 모델 `PinColors`에 있습니다.
- 테이블(V35, ERD "★ 새 테이블 — 지도 핀 색상 설정"):
  - `place_categories`: 카테고리 마스터. 카테고리 목록과 카테고리별 기본 핀 색(`default_pin_color`)은 **여기 한 곳에만** 둡니다.
    - `places.category` FK를 걸기 전에 V35가 기존 값을 마스터에 맞춥니다: 대소문자 · 앞뒤 공백만 다른 값은 그 코드로, 그래도 목록에 없는 값은 `ETC`로 바꿉니다(장소는 지우지 않음). 그래서 기존 데이터 때문에 FK 추가가 실패하지 않습니다(`PlaceCategoriesMigrationTest`). 코드에는 카테고리 enum이나 기본 색 맵을 두지 않고 이 표를 읽습니다. `places.category`는 아직 이 표를 FK로 가리키지 않습니다. `user_map_category_settings.category`는 FK로 가리킵니다.
  - `user_category_pin_colors`: 회원 × 카테고리 → 색 (시스템 탭). `category`는 `place_categories.code` FK. 행이 없으면 기본 색
  - `user_saved_pin_colors`: 회원 × 방문 상태 → 색 (커스텀 탭). 행이 없으면 `WANT_TO_GO` `LIME`, `VISITED` `GRAY`(코드 규칙). `GRAY`는 `V202612071900`에서 `CHECK`에 추가했고, 그 전 기본값 `WHITE`로 저장된 회원 행은 바꾸지 않습니다(#490)
- 항상 모든 방문 상태 · 카테고리에 색이 있습니다. 응답의 `system`은 `place_categories`의 모든 카테고리입니다.
- PUT에서 보낸 쪽은 키를 모두 채워야 합니다. 둘 다 없거나, 키가 빠지거나, 모르는 키 · 색이 있으면 400 `INVALID_PIN_COLORS`입니다. 두 카테고리가 같은 색이어도 됩니다. 두 쪽을 모두 검증한 뒤 **보낸 쪽 테이블만** 저장합니다(저장 핀만 바꿔도 카테고리 기본 색이 회원 행으로 굳지 않음).
- 저장은 항목마다 upsert하므로 같은 회원의 동시 요청도 기본 키 충돌이 없습니다. 팔레트 값은 코드(`SavedPinColor` · `SystemPinColor`)와 DB `CHECK`가 함께 막습니다. DB에 남은 모르는 색은 오류로 보지 않고 기본 색으로 읽습니다.
- 방문 상태는 savedplace의 개념이지만, place 도메인이 다른 모듈의 domain을 쓰지 않도록 핀 색 설정의 키(`SavedPinTarget`)로 따로 둡니다(6.1).
- 회원이 탈퇴해 익명화되면 `PinColorWithdrawalListener`가 `UserWithdrawnEvent`(user)를 같은 트랜잭션에서 받아 그 회원의 핀 색 설정 두 테이블을 지웁니다(#260). 실패하면 익명화도 되돌아가고, 이미 지웠으면 아무것도 하지 않습니다.

**지도 카테고리 칩 설정 (#294 · #295 · #296):** 내 지도 필터의 카테고리 칩을 회원마다 보이기/숨기기 · 순서 바꾸기 합니다. 카테고리 이름 변경 · 추가는 없습니다. 규칙은 도메인 모델 `MapCategoryChips`에 있습니다.
- 처음 설계는 `user` 모듈이었지만 카테고리 목록이 필요해 `place`로 옮겼습니다(2.2).
- 테이블(V202612071700, ERD "지도 카테고리 칩 설정"):
  - `place_categories.default_chip_position`: 저장한 설정이 없을 때 보일 칩과 순서(`SMALLINT`, UNIQUE, NULL이면 기본으로 숨김). 기본 핀 색처럼 기본값도 코드가 아니라 이 표에 둡니다. 지금은 `CAFE · RESTAURANT · SHOP · PARK · PHOTO_SPOT · EXHIBITION · STREET`(프론트 `FILTER_CATEGORIES`와 같음).
  - `user_map_category_settings`: PK `(user_id, category)`, `is_visible`, `position`(0부터, `UNIQUE(user_id, position) DEFERRABLE INITIALLY DEFERRED`로 순서를 한꺼번에 바꾸는 중간 위반을 막음 · 8.4 #4). `category`는 `place_categories.code` FK. `users`는 CASCADE 없이 탈퇴 이벤트로 지웁니다.
- 숨긴 칩도 `is_visible = false` 행으로 남깁니다. 그래서 행이 하나도 없으면 '저장 안 함'(기본값), 행이 있고 모두 숨김이면 빈 목록으로 구분됩니다.
- GET은 저장한 적이 없으면 기본값을 주고 행을 만들지 않습니다. 저장한 뒤에 생긴 카테고리(행 없음)는 숨김으로 보고, 카테고리 목록에 없는 행은 건너뜁니다.
- PUT(#296)은 보일 카테고리를 칩 순서대로 받아 **모든 카테고리** 행을 저장합니다. 보낸 것은 `is_visible = true`로 0부터 보낸 순서, 나머지는 `false`로 그 뒤에 코드 순서입니다. 그래서 빈 목록으로 저장해도 '모두 숨김'으로 남고 기본값으로 돌아가지 않습니다.
- 검증: 본문 · `categories`가 없거나, 배열이 아니거나, 문자열이 아닌 원소 · 모르는 코드(대소문자까지 같아야 함) · 중복이 있으면 400 `INVALID_MAP_CATEGORIES`이고 아무것도 저장하지 않습니다. 요청은 `JsonNode`로 받아 원소가 문자열인지 직접 봅니다(#300과 같은 이유).
- 저장은 행마다 `INSERT … ON CONFLICT (user_id, category) DO UPDATE`이고 항상 카테고리 코드 순서로 씁니다. 같은 회원의 요청이 동시에 와도 기본 키 충돌 · 교착 없이 줄을 서고, 마지막에 커밋한 요청의 설정이 그대로 남습니다. 순서를 바꾸는 중간에 position이 겹치는 것은 지연 UNIQUE가 커밋 때만 확인합니다.
- 회원이 탈퇴해 익명화되면 `MapCategoryWithdrawalListener`가 `UserWithdrawnEvent`를 같은 트랜잭션에서 받아 그 회원의 행을 지웁니다(핀 색 설정과 같음). 실패하면 익명화도 되돌아갑니다.
- 테스트: `MapCategoryChipsTest`(규칙), `MapCategoryIntegrationTest`(SQL · 보안 필터 · 검증 · 지연 UNIQUE), `MapCategoryConcurrentSaveIntegrationTest`(동시 저장), `MapCategoryWithdrawalIntegrationTest`(탈퇴 정리).

**회원 장소 제보와 관리자 심사 (#311)**
- `PlaceSubmissionService.submit`은 인증 회원 소유의 활성 CUSTOM · PRIVATE 원본을 공개 UUID로 조회하고, 같은 트랜잭션에서 `FOR SHARE` 잠금을 잡아 주소 · 좌표를 복사합니다. 이름 · 카테고리 · 설명은 검증한 요청값을 쓰고 제보자 id는 인증 주체에서 읽습니다. 새 제보의 `imageUrl`은 `null`입니다.
- `place_submissions.source_place_public_id UUID NULL`은 접수 원본을 식별합니다. 원본 삭제 후에도 UUID와 접수 시점 스냅샷을 보존하기 위해 FK를 두지 않습니다. `place_id`는 승인으로 생성한 공개 장소의 내부 id를 참조하는 FK이며, 응답의 `placeId`는 그 장소의 공개 UUID입니다.
- 부분 유니크 인덱스 `ux_place_submissions_active_source`는 원본 UUID가 있고 상태가 `PENDING` 또는 `APPROVED`인 행에 적용합니다. `ON CONFLICT ... DO NOTHING RETURNING id`가 결과를 반환하지 않으면 409 `PLACE_SUBMISSION_ALREADY_EXISTS`입니다. 동시 접수도 동일하게 처리하며, `REJECTED` 이력만 있는 원본은 다시 제보할 수 있습니다.
- 승인은 스냅샷으로 새 UUID의 SYSTEM · PUBLIC 장소(`owner_id=null`)를 만들고, 제보가 여전히 `PENDING`일 때만 승인으로 갱신합니다. 같은 트랜잭션에서 갱신에 실패하면 새 장소도 롤백됩니다. 동시 심사나 재심사는 409 `ALREADY_REVIEWED`입니다. 반려는 사유 · 심사자 · 심사 시각을 기록하고 공개 장소를 만들지 않습니다. 제보 행의 `reviewer_admin_id`에 심사자를 기록하며 별도 `admin_action_logs`는 추가하지 않습니다.
- 승인 장소는 일반 공개 지도와 `system=true` 조회에 포함됩니다. 원본 CUSTOM · PRIVATE 장소와 그 소유자, 기존 저장 장소 · 컬렉션 · 메모 · 사진 · 방문 상태를 유지하며 승인으로 저장 장소를 추가하지 않습니다.
- 마이그레이션 파일은 `V57__track_place_submission_sources.sql`입니다. 기존 제보의 원본 UUID는 `NULL`로 남고 기존 승인 장소도 유지합니다.

**관리자 장소 관리 (#165~#167)**

[공통 API 계약](common_blueprint.md#511-관리자-지도-장소와-사진) 기준으로 place 모듈의 `adapter.in.web.admin.AdminPlaceController`가 CRUD를 제공합니다. `AdminPlaceQueryService` → `AdminPlaceQueryPort` → `adapter.out.persistence.query.AdminPlaceQueryPersistenceAdapter`가 목록과 상세를 조회합니다. 기존 PostGIS의 longitude = X, latitude = Y입니다. 상세와 영업시간을 같은 읽기 스냅샷에서 가져옵니다. 레거시 출처는 문자열 그대로 반환합니다.

`AdminPlaceCommandService`는 `AdminPlaceMutationPort`와 `AdminPlaceMutationPersistenceAdapter`, `PlaceHoursPersistencePort`와 `PlaceHoursPersistenceAdapter`를 통해 씁니다. 관리자 등록은 공개 UUID와 SYSTEM·PUBLIC을 서버에서 정하고 회원 저장 행을 만들지 않습니다. 수정·삭제는 장소 행을 잠그며 활성 PUBLIC SYSTEM만 변경합니다. 장소, 두 시간 테이블과 `AdminActionLogUseCase` 기록은 같은 트랜잭션입니다. 값이 같아 변경이 없는 PATCH는 감사 기록을 추가하지 않습니다. 삭제는 `deleted_at`만 설정하고 참조를 보존합니다.

인증 주체는 `@CurrentAdmin` 및 `AdminPrincipal`에서 받고 `AdminAccountStatusFilter`와 ROLE_ADMIN을 적용합니다. 쓰기는 `AdminPlaceWriteAccessUseCase`로 SUPER_ADMIN·OPERATOR만 허용하고 STAFF는 조회만 가능합니다. 기존 CSRF를 그대로 사용합니다. `AdminSessionController`와 `AdminSessionService`가 아이디·BCrypt 비밀번호, 세션 생성·로그아웃, 내 역할 조회를 처리합니다. 관리자 전용 쿠키는 15분 유휴 만료를 사용합니다. `AdminSessionAuthenticationFilter`는 관리자 경로에서만 세션을 읽고, 회원 JWT는 기존 경로를 유지합니다.

**관리자 역할과 계정 관리 (#502)**
- 역할은 `SUPER_ADMIN`(최고 관리자) · `OPERATOR`(관리자) · `STAFF`(스태프, 옛 `CS`)입니다. 기능별 최소 역할은 `admin.domain.vo.AdminPermission` 한 곳에 두고, 다른 모듈은 `AdminPlaceWriteAccessUseCase` · `AdminCreatorAccessUseCase` · `AdminFinancialAccessUseCase` · `AdminModerationAccessUseCase`로만 묻습니다. `lock…` 메서드는 호출자 트랜잭션에서 관리자 행을 `FOR SHARE`로 잠가, 처리 중에 정지 · 역할 변경이 끼어들지 않게 합니다.
- 경로 단위 인가: `AdminAccountStatusFilter`가 매 요청 `AdminAccessVerifier.activeRole`로 DB 역할을 읽어 `ADMIN_ROLE_<역할>` 권한을 붙이고, `SecurityConfig` 관리자 체인이 `SUPER_ADMIN_PATHS` · `OPERATOR_PATHS`로 막습니다. 기능 단위(영구 정지 · 제재 해제, 등급 정의, 정산 마감)는 각 서비스가 다시 확인합니다. 표는 common_blueprint 5.28입니다.
- 계정 관리(`AdminAccountManagementService`): 요청자 `FOR SHARE` → 대상 `FOR UPDATE` 순서로 잠그고, `AdminRole.canManage`(계정 관리 권한 + 더 높은 등급, 최고 관리자는 대상 불가)로 판단합니다. 상태 전이는 `Admin` 애그리거트(정지 = DISABLED + 사유, 해제, 삭제 = DELETED)가 하고, 같은 트랜잭션에서 `admin_action_logs`(target_type=ADMIN)에 남깁니다. 삭제는 작업 기록 FK(RESTRICT) 때문에 행을 남깁니다.
- 마이그레이션 `V202612072100`: `CS`→`STAFF`, 상태에 `DELETED`, `status_reason` · `status_changed_at` · `created_by` · `last_login_at` 추가.
- 비밀번호 초기화 후 세션 끊기: `admins.session_version`(마이그레이션 `V202612072300`)을 `Admin.changePassword`가 1 올립니다. 로그인 때 그 값을 `AdminPrincipal.sessionVersion`으로 세션에 담고, `AdminAccessVerifier.activeRole(id, sessionVersion)`이 DB 값과 다르면 empty를 돌려줘 필터가 정지 · 삭제 때와 같이 세션을 무효로 만듭니다.
- 접속 기록 · IP 차단: `AdminSessionService`가 로그인 성공 · 실패 · 로그아웃을 `admin_access_logs`에 남깁니다(트랜잭션 밖이라 실패 예외 전에 커밋). 차단 확인은 `AdminIpBlockFilter`(auth, 관리자 체인, CSRF 앞)가 `AdminIpBlockVerifier`(common SPI, 구현 `AdminIpBlockService`)로 하고, 로그인 요청만 서비스가 확인해 `BLOCKED_IP`로 기록합니다. 실제 IP는 `common.web.ClientIp`입니다. 마이그레이션 `V202612072200`. 테스트 `ClientIpTest` · `AdminIpBlockTest` · `AdminAccessHttpIntegrationTest`.
- 테스트: `AdminRoleTest` · `AdminTest`(규칙), `AdminAccountHttpIntegrationTest`(계층 · 정지 후 401 · 작업 기록 · 스태프 경로), `AdminOperationsSecurityIntegrationTest`(역할별 조회 경로).

사진은 `media.adapter.in.web.AdminMediaController`와 `AdminMediaUploadService`가 담당합니다. `S3StorageAdapter`가 조건부 PUT을 서명하고 확인 시 HEAD와 ETag 조건부 범위 GET으로 서버가 파일을 검사합니다. `AdminPlaceMediaAccessUseCase`로 연결 시 미디어 행을 잠급니다. 같은 사진의 다른 장소 연결을 거절하고, 삭제된 장소의 사진 참조도 보존합니다. 교체·제거 전에 외부 객체를 지우지 않습니다. 실제 저장소와 자동 미참조 객체 정리는 [실행 가이드](backend/README.md#관리자-지도-검증과-배포-점검)를 참고합니다.

**관리자 지도 ERD와 배포 순서**

| 테이블 | 식별자·관계·보존 규칙 |
| --- | --- |
| `places` | 내부 BIGINT, 공개 UUID UNIQUE, `location geography(Point,4326)`, V18의 `location::geometry` GiST. `image_media_id`는 논리 미디어 참조, `image_url`은 조회용 공개 주소. 삭제 시 행을 유지 |
| `place_business_hours`, `place_hours_exceptions` | V22에서 생성. 각각 `places.id` FK RESTRICT, `(place_id, day_of_week)`와 `(place_id, exception_date)` UNIQUE. 요일·시간 범위, 정기 휴무의 두 0, 예외 휴무의 두 NULL을 CHECK |
| `media_files`, `admins` | V21의 회원 FK 유지. 관리자 미디어 확장이 관리자 FK RESTRICT, 한 소유자만 허용하는 CHECK, 관리자 전용 `ADMIN_PLACE_IMAGE` CHECK를 추가 |
| `admin_action_logs` | 관리자 FK와 선택 신고 FK를 유지. PLACE 대상 내부 BIGINT를 `target_id`에 기록하며 `places`로 연결되는 물리 FK는 없음 |
| `saved_places`, `feed_places`, `collection_places`, `place_submissions` | 기존 장소 FK와 연결 행을 유지. 소프트 삭제는 행에 영향을 주지 않음. 회원 화면의 표시 정책은 별개로 협의 |

이슈 #165의 `place_outs_exception` 요구는 `place_hours_exceptions`가 충족합니다. dev의 V1~V28 다음에 영업시간 V29, 관리자 미디어 V30, 사진 조회용 일반 부분 인덱스 V31을 적용합니다. V30은 V28의 사진 용도 컬럼을 재사용합니다. V31은 `image_media_id IS NOT NULL`인 장소를 인덱싱해 소프트 삭제 장소의 사진 점유도 보존합니다. 예전 관리자 V22·V23 적용 환경은 DBA가 전환을 검증하기 전까지 배포를 보류합니다.

회원 지도 `GET /places`는 같은 활성 PUBLIC 장소 마스터를 읽으므로 새 UUID, 기본 정보와 좌표 변경, 소프트 삭제를 다음 조회에 반영합니다. 회원 상세 `GET /places/{placeId}`는 savedplace의 `MemberPlaceDetailService`가 place의 `PublicPlaceDetailUseCase`(같은 장소 상세 읽기 재사용)와 본인 저장 조회(`SavedPlaceQueryPort`)를 한 스냅샷에서 묶습니다(savedplace → place, 6.2). 영업 중 계산과 당일 예외가 익일 영업에 미치는 영향은 별도 계약으로 확정합니다.


### route
지금은 API가 없고, plan이 부르는 `TravelTimeQueryUseCase`의 `walkingCallsNeeded(points)`(새로 부를 쌍 수) · `matrix(points, allowWalkingCalls)`(이동 시간 표, 결과에 카카오가 답한 호출 수 `walkingAnswers`) · `legs(points)`(이어지는 구간 · 경로, 카카오를 부르지 않음)만 있습니다(#395 · #405 · #416). 동선 구간 API는 plan의 `GET /plans/{planId}/route-legs`입니다(`PlanRouteUseCase.legs`).

- `TravelTimeQueryService`: 장소 쌍마다 ① 직선거리 × 1.3이 2km 넘으면 `StraightLineEstimator` 어림값(부르지 않음) ② `TravelLegCachePort`에 있으면 그 값 ③ 없으면 `WalkingRoutePort`로 실제 도보, 한 번 계산에 `pickong.route.walking.max-calls-per-request`(60)번까지 동시에 `concurrency`(6)개씩 가상 스레드로, 전체 `timeout`(8초) ④ 키 없음 · 실패 · 길 없음 · 상한 · 시간 초과 · 부르지 않기로 했으면 어림값. 걷는 길은 오가는 방향이 같다고 보고 한 쌍에 한 번만 부릅니다. 외부 호출이 있어 트랜잭션이 없고, `PlanRouteService`도 트랜잭션 없이 일정을 읽고 부릅니다.
  - `walkingCallsNeeded(points)`로 새로 부를 쌍 수를 먼저 알려 주고, `matrix(points, allowWalkingCalls)`는 plan이 허락할 때만 부릅니다(#416). `legs`는 언제나 부르지 않습니다(캐시 · 어림값만).
  - `WalkingRoutePort.walk`는 `WalkingRouteResult`(FOUND · NO_ROUTE · FAILED)를 돌려줍니다. 찾은 길은 `cache.ttl`(하루), 길이 없다는 답은 어림 구간으로 `cache.no-route-ttl`(1시간) 캐시하고, 실패는 캐시하지 않습니다.
- **회원별 하루 제한 (#416, plan):** `PlanRouteService.suggest`가 새로 부를 쌍이 있을 때만 `PlanRouteUsagePort.tryUse`로 오늘(한국 시간) 횟수를 하나 씁니다(`pickong.plan.route.walking-daily-limit`, 기본 5). `PlanRouteUsageAdapter`가 회원별 `pg_advisory_xact_lock`(`plan-route-walking:` + 회원 id) 안에서 지난날 이력 정리 · 세기 · 남기기를 한 트랜잭션으로 해 동시 요청이 넘지 못하게 합니다(#354와 같은 방식). 다 썼으면 부르지 않고 `walkingLimited: true`. 쓴 뒤 카카오 호출이 모두 실패해(`walkingAnswers` = 0, 장애 · 시간 초과) 실제 도보를 하나도 받지 못하면 그 1번을 되돌립니다(`cancel`). 이력(`plan_route_walking_uses`)은 탈퇴 익명화 때 일정과 함께 지웁니다.
- **저장한 도보 구간 (#418, plan):** `PlanCommandService.update`가 장소 목록을 바꿨을 때 다시 읽은 순서로 `TravelTimeQueryUseCase.legs`(캐시 · 어림만, 카카오 호출 없음)를 받아, 실제 도보(`estimated=false`)인 이어지는 구간을 `PlanRouteLegPort.sync`로 남깁니다(`plan_route_legs`, 쌍은 작은 항목 id → 큰 항목 id 방향으로 한 번, 경로는 jsonb `[[위도, 경도]]`, `expires_at` = 저장 시각 + `pickong.plan.route.saved-leg-ttl`(7일)). 더는 이어지지 않거나 만료된 행은 지우고, 캐시에 없는 쌍의 기존 행은 둡니다. 다시 저장하지 않는 일정의 만료된 행은 `PlanRouteLegCleanupScheduler`가 매일 04:25(한국 시간, `pickong.plan.route.saved-leg-cleanup-cron`)에 지웁니다. `legs`가 카카오를 부르지 않는다는 전제로 저장 트랜잭션 안에서 부릅니다. 항목 · 일정이 지워지면 외래 키로 함께 지워집니다. `PlanQueryAdapter`가 상세 조회에서만(목록은 빈 배열) 만료되지 않은 행 중 지금 순서에서 이어지는 쌍을 그 방향으로 `PlanResult.routeLegs`에 붙이고, `PlanRouteService.legs`는 어림 구간을 저장 구간으로 바꿔 줍니다.
- `KakaoWalkingRouteAdapter`(`adapter/out/external/directions`): 카카오맵 도보 경로 조회(카카오디벨로퍼스 `GET https://dapi.kakao.com/v2/routing/walk`, `Authorization: KakaoAK {KAKAO_REST_API_KEY}`). x = 경도 · y = 위도, `totalTime`(초) → 분(반올림, 최소 1), 단계마다의 `path.points`를 이어 경로. 결과는 `WalkingRouteResult`로, `status`가 OK면 FOUND, OK가 아니면(`TOO_FAR_AWAY` 등) NO_ROUTE, 호출 실패 · 응답 오류면 FAILED. 무료 쿼터를 다 쓰면(400, code -10) 그날(한국 시간) 끝까지 부르지 않습니다. 키가 없으면 부르지 않습니다(테스트 설정은 키를 비움).
- `InMemoryTravelLegCacheAdapter`(`adapter/out/external/cache`): 좌표 소수 6자리로 맞춘 쌍 → 구간, 넣을 때 정한 기한, 최대 `cache.max-entries`(5,000)칸이고 넘으면 오래 안 쓴 것부터 지웁니다(LRU). 구간 하나가 좌표 20점 안팎(실제 응답으로 확인)이라 칸당 수 KB입니다. 카카오 운영정책 제5조 20호(사용자 경험 개선 목적 외 캐시 · 최신 유지 안 함 금지) 때문에 이 route 캐시는 DB에 쌓지 않습니다. 서버가 여러 대가 되면 공유 캐시로 바꿉니다.
  - 예외는 **사용자가 저장한 동선의 구간**뿐이고, plan이 기한(7일)을 두고 `plan_route_legs`에 남깁니다(#418, 위 '저장한 도보 구간'). 회원이 고른 동선을 일정 화면에 보여 주려는 것(사용자 경험 개선 목적)이고, 본인만 보는 일정이라 다른 사람에게 제공하지 않으며(30호), 기한이 지나면 읽지 않고 지운 뒤 동선 추천을 다시 받아야 새로 남아 최신으로 유지합니다. 카카오 결과를 오래 쌓거나 다른 기능에 재사용하지 않습니다.
- 설정은 `WalkingRouteProperties`(`pickong.route.walking.*`, 캐시는 `.cache.*`) 하나로 읽고, 모든 값을 `application.yml`에 적어 둡니다.

아래 API는 **만들지 않았습니다**.

| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| GET | `/travel-times?originPlaceId&destinationPlaceId&mode` | `TravelTimeQueryUseCase.between` |

### savedplace
저장 · 수정 · 삭제는 **여러 건을 한 번에** 처리합니다. 프론트(`entities/place/api/placeApi.ts`)와 mock(`mocks/handlers/places.ts`)이 팀에서 정한 이 형식으로 만들어져 있어, 이전의 한 건 단위 경로(`/saved-places/{savedPlaceId}`, `/visit`, `/batch`)를 대신합니다 (2026-11-26).

| 메서드 | 경로 | 입력 포트 · 메서드 | 상태 |
| --- | --- | --- | --- |
| GET | `/saved-places` | `SavedPlaceQueryUseCase.myList` | 구현됨. 항목별 `canSubmitPlace`를 일괄 계산. 인증 회원 소유의 활성 CUSTOM · PRIVATE 장소이고 대기 · 승인 이력이 없으면 `true`. 원본 소유자 id와 타인의 제보 상태는 반환하지 않음. 남의 장소를 가져온 복제본이면 `copiedFromPlaceId`(원본 공개 id, 아니면 null, #509) |
| GET | `/places/{placeId}` | `MemberPlaceDetailUseCase.get` | 구현됨. 회원 장소 상세(common_blueprint.md 회원 공개 상세). 장소는 place의 `PublicPlaceDetailUseCase`, `saved`는 본인 저장 기록 또는 `null`(남의 장소를 복제본으로 가져왔으면 원본 id로 열어도 그 기록, #509). 비인증 401, 잘못된 UUID 400, 미존재 · 볼 수 없는 PRIVATE · 소프트 삭제 404. 내가 만든 PRIVATE 장소, 내가 볼 수 있는 게시물에 올라간 PRIVATE 장소는 200(#312, 8.3 #6) (`MemberPlaceDetailControllerIntegrationTest`, #149) |
| POST | `/places` | `MyPlaceUseCase.create` | 구현됨 (#312). 내 장소 만들기: place의 `CustomPlaceUseCase`로 CUSTOM · 비공개 장소를 만들고 같은 트랜잭션에서 내 지도에 저장(`source_type` CUSTOM). 본문 `{ name, lat, lng, category, description }`(visibility · imageUrl은 받지 않음) → 201 `PlaceDto` + `savedPlaceId`. 400 `SUBMISSION_NAME_REQUIRED` · `NAME_TOO_LONG`(40자) · `CATEGORY_REQUIRED` · `INVALID_CATEGORY`(place_categories) · `DESCRIPTION_TOO_LONG`(200자) · `INVALID_COORDINATES`. 장소 직접 추가 · 게시물 작성의 장소 연결 · 링크 가져오기의 위치 바로잡기가 함께 씀 (`MyPlaceIntegrationTest`) |
| DELETE | `/places/{placeId}` | `MyPlaceUseCase.delete` | 구현됨 (#508). 직접 등록한 장소 삭제 → 204. ① place `CustomPlaceUseCase.delete`(잠금 · 게시물과 일정 정리 이벤트 · 소프트 삭제, 내 장소가 아니거나 형식이 틀린 id면 404 `PLACE_NOT_FOUND`) ② 그 장소의 내 저장 장소를 `SavedPlaceCommandUseCase.delete`(잠금 → `SavedPlaceDeletingEvent`로 컬렉션 구성 장소 정리 → 삭제, 사진 연결은 FK CASCADE)로 지움. 한 트랜잭션. 남이 가져간 복제본(#509)은 남음 (`MyPlaceDeleteIntegrationTest`) |
| GET | `/saved-places?bbox=` | `SavedPlaceQueryUseCase.myInBounds` | 이후 설계. 프론트는 전체 목록을 받아 화면에서 거름 |
| POST | `/saved-places` | `SavedPlaceCommandUseCase.save` | 구현됨 (#145). 게시물 찜 · 링크 추출 결과 저장 모두 이 API |
| PATCH | `/saved-places` | `SavedPlaceCommandUseCase.update` | 구현됨 (#145). 방문 상태 · 메모 |
| DELETE | `/saved-places` | `SavedPlaceCommandUseCase.delete` | 구현됨 (#145) |
| POST | `/saved-places/{savedPlaceId}/photos` | `SavedPlacePhotoUseCase.addPhoto` | 구현됨 (#292). 본문 `{ mediaId }` → 201 `{ id, url, createdAt }`. 아래 '저장 장소 사진' 참고 |
| DELETE | `/saved-places/{savedPlaceId}/photos/{photoId}` | `SavedPlacePhotoUseCase.removePhoto` | 구현됨 (#293). 204. 연결 · 사진 기록 · 저장소 파일까지 지움 |
| PUT | `/saved-places/{savedPlaceId}/photos/{photoId}` | `SavedPlacePhotoUseCase.replacePhoto` | 구현됨 (#310 리뷰). 본문 `{ mediaId }` → 200 `{ id, url, createdAt }`. 한 트랜잭션에서 바꿔 실패하면 기존 사진이 남음 |
| (조회) | `GET /saved-places` · `PATCH /saved-places` · `GET /places/{placeId}`의 `saved` | `SavedPlaceQueryUseCase` 등 | 구현됨 (#292). 저장 장소 응답의 `photo`로 내려줌 (별도 목록 API 없음) |
| GET · PUT | `/me/places/{placeId}/tags` | `SavedPlaceTagUseCase.tagsOf / replaceTags` | 이후 구현. ERD `saved_place_tags` (8.1 #7) |
| GET | `/users/{username}/saved-places` | `SavedPlaceQueryUseCase.publicMapOf` | 공개 기준 미정 (8.1 #3) |

**공통 규칙**
- 모두 로그인이 필요합니다. 비로그인은 401입니다.
- 장소는 공개 id(`places.public_id`), 저장 장소는 DB `id`를 문자열로 주고받습니다 (common 5.4).
- 본인의 저장 장소만 다룹니다. 요청한 `ids` 중 본인 것이 아닌 id와 없는 id는 **오류 없이 건너뜁니다** (mock과 같음).
- 응답의 저장 장소 한 건은 `GET /saved-places`의 항목(`SavedPlaceResponse`)과 같은 형식입니다.
- 응답의 `collectionIds`는 그 저장 장소를 담은 **내 컬렉션의 공개 id**입니다(#571). 내 컬렉션 목록(`GET /collections`)과 같은 기준으로 삭제 · 관리자 숨김 컬렉션은 빼고, 내 목록과 같은 순서(`sort_order, id`, #584)입니다. 담긴 곳이 없으면 빈 목록입니다. `SavedPlaceQueryAdapter`가 `collection_places` · `collections`를 읽기 전용 SQL로 읽습니다(6.1 조회 예외, 출처 컬렉션을 읽던 것과 같음). collection 코드는 import하지 않으므로 6.2 그래프에 화살표를 더하지 않습니다. 통합 테스트는 `SavedPlaceCollectionIdsIntegrationTest`입니다. 응답 필드만 채운 것이고, 요청의 `collectionIds`(저장하면서 담기)는 아래와 같이 아직 받지 않습니다.

**POST `/saved-places` — 저장 (찜콩)**

```json
// 요청
{ "placeIds": ["<장소 공개 id>", "..."], "collectionIds": [], "source": { "type": "POST", "refId": "...", "label": "○○님 게시물" } }
// 응답 200
{ "createdPlaceIds": ["새로 저장한 장소 공개 id"], "linkedPlaceIds": ["이미 저장되어 있던 장소 공개 id"] }
```

- `placeIds`의 중복은 하나로 합칩니다. 비어 있으면 400입니다.
- 장소가 없거나 볼 수 없으면(삭제됨, 남의 비공개 장소) 404이고, 이때는 아무것도 저장하지 않습니다.
- **남의 내 장소(CUSTOM, 내가 볼 수 있는 게시물에 올라와 있어 저장할 수 있음)는 내 복제본을 저장합니다(#509, 8.3 #6).** place의 `CustomPlaceUseCase.copyFor`가 같은 트랜잭션에서 이름 · 주소 · 지역 · 위치 · 카테고리 · 설명을 복사해 내 소유 CUSTOM · PRIVATE 장소를 만들고(`INSERT … SELECT … ON CONFLICT DO NOTHING`), 이미 같은 원본에서 만든 살아 있는 복제본이 있으면 그것을 씁니다. 출처 게시물 연결(`source_feed_id`)은 원본이 그 게시물에 들어 있는지로 판단하고, 응답의 `createdPlaceIds` · `linkedPlaceIds`는 요청한 원본 id입니다. SYSTEM 장소와 내가 만든 장소는 원래 장소를 저장합니다. 남의 CUSTOM을 볼 수 있는 길은 게시물뿐이라(`placeVisibleTo`), 컬렉션 · 링크 가져오기 · 검색에서는 복제가 일어나지 않습니다 (`SharedCustomPlaceCopyIntegrationTest`).
- 이미 저장한 장소는 새로 만들지 않고 `linkedPlaceIds`에 넣습니다. 회원당 장소 하나는 한 번만 저장됩니다(`uk_saved_places_user_place`). 방문 상태 · 메모 · 저장 시각 · 처음 출처는 바뀌지 않습니다.
- 새로 저장한 장소는 `WANT_TO_GO`, 메모 없음으로 시작합니다.
- `source`를 생략하면 직접 저장(`SEARCH`)입니다. 출처는 ERD(`saved_places`)의 컬럼에 아래처럼 저장합니다. 출처는 처음 저장할 때만 남기고, 이미 저장한 장소를 다시 저장해도 바꾸지 않습니다.

| 요청 `source.type` | `source_type` | `source.refId` | `source.label` | 응답 `source.type` |
| --- | --- | --- | --- | --- |
| `POST` (게시물에서 찜) | `FEED` | 게시물 공개 id → `source_feed_id` | `source_label` | `POST` |
| `COLLECTION` (다른 사람 컬렉션에서 찜) | `COLLECTION` | 컬렉션 공개 id → `source_collection_id` | `source_label` | `COLLECTION` |
| `LINK_IMPORT` (AI 링크 가져오기) | `LINK_IMPORT` | 원문 URL → `source_url` | `source_label` | `LINK_IMPORT` |
| `SEARCH` (검색 · 지도에서 저장) | `SEARCH` | 없음 | `source_label` | `SEARCH` |
| `CUSTOM` (직접 등록한 장소) | `CUSTOM` | 없음 (대상은 `place_id`로 알 수 있음) | `source_label` | `CUSTOM` |
| (API로 받지 않음) | `PLAN_VISIT` | 일정 방문 기록으로 저장할 때 서버가 씀 | | `SEARCH`로 보냄 (프론트에 값 없음) |

- 출처 값은 ERD 메모(`saved_places.source_type`)를 따릅니다. 프론트가 게시물을 `POST`라고 부르는 것만 `FEED`로 바꾸고 나머지는 이름이 같습니다.
- `source_feed_id`는 `FEED`일 때만, `source_collection_id`는 `COLLECTION`일 때만 채웁니다(둘 중 최대 1개, ERD 제약 ④). 게시물 · 컬렉션 공개 id를 내부 id로 바꾸는 조회는 savedplace의 `adapter/out/persistence/query/` 아래 `*QueryAdapter`에서 `feeds` · `collections`를 읽기만 합니다(6.1의 조회 예외).
- **출처 연결 조건 (#193 리뷰):** 출처 id는 다음을 모두 만족할 때만 연결합니다. 하나라도 어긋나면 저장은 막지 않고 출처 id 없이 종류 · 문구만 남깁니다. 볼 수 없는 출처가 있다는 사실도 드러내지 않습니다.
  - 게시물 · 컬렉션이 삭제되지 않았고 숨김이 아닐 것 (숨김은 작성자도 연결 불가, `Feed.ensureAcceptsInteraction`과 같은 기준)
  - 저장하는 회원이 공개 범위상 볼 수 있을 것: `PUBLIC`은 모두, `FOLLOWERS`는 본인과 팔로워(`follows`), `PRIVATE`는 본인 (`Visibility.allows`와 같은 기준)
  - 유료 컬렉션(`price`)은 구매 기록(`collection_purchases`)이 생기기 전까지 본인 것만
  - 저장하는 장소가 그 출처에 실제로 들어 있을 것 (`feed_places` · `collection_places`). 여러 장소를 한 번에 저장하면 들어 있는 장소에만 연결합니다
  - savedplace는 feed · collection 모듈에 의존할 수 없어(6.2) 위 규칙을 `query/SourceVisibilitySql`의 SQL 조건(`readableBy` · `collectionUnlockedFor`)으로 옮겨 둡니다. 원래 규칙이 바뀌면 함께 고칩니다. 차단(#179): 둘 중 누구든 상대를 차단했으면 본인 것이 아닌 한 볼 수 없음(`user_blocks` 양방향, `Visibility.allows(BLOCKED)`와 같은 규칙). 출처 연결 · 기존 저장 장소의 refId · 출처 컬렉션을 `SavedPlaceCommandIntegrationTest`에서 확인함.
- 응답의 `source.refId`는 게시물 · 컬렉션의 공개 id, 링크 가져오기는 원문 URL입니다. 게시물 · 컬렉션은 **지금 이 회원이 열 수 있을 때만** 내보냅니다. 저장 뒤 삭제 · 숨김(작성자 제외)되거나 공개 범위가 바뀌거나 팔로우를 끊거나, 남의 컬렉션이 유료로 바뀌면 `refId`는 `null`이고, 출처 종류 · 문구와 저장 기록은 그대로입니다(다시 볼 수 있게 되면 다시 나옴). `source.label`은 저장한 `source_label`이고, 없으면 종류별 기본 문구("게시물에서 저장" 등)입니다.
- **원문 URL 검증:** `SavedPlaceOrigin`이 URI로 파싱해 scheme이 `http` · `https`이고 host가 있으며 사용자 정보(`user@host`)가 없는 2,048자 이하 절대 주소만 `source_url`에 남깁니다(앞뒤 공백 제거). 맞지 않으면 저장은 하되 URL은 비웁니다. 서버가 이 주소에 직접 접속하게 되면 SSRF 검증(사설 · 루프백 주소 차단)을 그쪽에 따로 둡니다.
- **링크 가져오기의 `refId`:** 지금 프론트 · mock은 추출 작업 id를 보내지만, ERD에는 작업 id를 담을 칸이 없고 `source_url`(원문 주소)만 있습니다. 프론트가 원문 URL을 보내도록 바꿉니다(프론트 작업).
- **`source_collection_id`:** V22에서 컬럼과 FK(`ON DELETE SET NULL`), `COLLECTION`일 때만 채우는 CHECK를 추가했습니다(#145). 연결 조건은 위의 "출처 연결 조건"과 같습니다.
- `collectionIds`(저장하면서 컬렉션에 담기)는 이벤트로 collection에 넘깁니다(8.1 #13, `SavedPlaceCollectionsChangedEvent`). 리스너를 만들기 전까지는 **값이 있으면 400 `COLLECTION_LINK_NOT_SUPPORTED`** 로 거절합니다(받고 무시하면 성공처럼 보이므로, #193 리뷰). 프론트는 컬렉션을 고르지 않아도 `collectionIds: []`를 보내므로 빈 목록은 받습니다. PATCH의 `add/set/removeCollectionIds`도 같습니다.

**DB 맞추기 (V22, #145):** `V17__create_saved_places.sql`은 이전 JPA 엔티티를 기준으로 만들어 ERD와 달랐습니다. `V22__align_saved_places_with_erd.sql`로 ERD에 맞췄습니다. `source_collection_id` FK 때문에 `collections`(V19) 뒤에 둡니다(기존 값은 `COLLECTION_SNAPSHOT`→`COLLECTION`, `AI_IMPORT`→`LINK_IMPORT`, 그 밖→`SEARCH`, `NOT_INTERESTED`→`WANT_TO_GO`로 옮김).

| 항목 | 이전 (V17) | V22 이후 (ERD) |
| --- | --- | --- |
| 출처 종류 | `source` VARCHAR(30), NULL 허용, CHECK 없음 | `source_type` VARCHAR(15) NOT NULL, CHECK `FEED` · `COLLECTION` · `LINK_IMPORT` · `SEARCH` · `CUSTOM` · `PLAN_VISIT` |
| 출처 문구 · 원본 URL | 없음 | `source_label` VARCHAR(100), `source_url` TEXT 추가 |
| 출처 컬렉션 | 없음 | `source_collection_id` (FK → collections, `ON DELETE SET NULL`) |
| 출처 id 제약 | `source_feed_id`는 FEED일 때만 | + `source_collection_id`는 COLLECTION일 때만, 둘 중 최대 1개 |
| 방문 상태 | CHECK에 `NOT_INTERESTED` 포함 | `WANT_TO_GO` · `VISITED`만 |
| 메모 | TEXT | VARCHAR(500) |

코드의 `SavedPlaceSource` · `VisitStatus`도 ERD 값으로 바꿨습니다. 프론트 출처 값(`POST` 등)과의 변환은 웹 어댑터의 `SourceTypes`가 합니다. 새로 저장할 때는 `INSERT … ON CONFLICT DO NOTHING`으로 넣어, 같은 장소를 동시에 저장해도 UNIQUE 위반 없이 한 건만 남고 나머지는 `linkedPlaceIds`가 됩니다. 한 요청에서 다루는 id는 100개까지입니다(넘으면 400 `TOO_MANY_PLACES`).

**PATCH `/saved-places` — 방문 상태 · 메모 수정**

```json
// 요청: ids 외의 값은 모두 선택. 보낸 값만 바꿉니다
{ "ids": ["12", "15"], "visitStatus": "VISITED", "memo": "다음엔 창가 자리" }
// 응답 200: 바뀐 저장 장소 목록 (본인 것만)
[ { "id": "12", "place": { ... }, "visitStatus": "VISITED", ... } ]
```

- `visitStatus`는 `WANT_TO_GO` · `VISITED`만 받습니다(ERD 제약 ④). 다른 값은 400입니다.
- `VISITED`로 바꾸면 `visited_at`에 현재 시각을, `WANT_TO_GO`로 바꾸면 `null`을 넣습니다.
- `memo`는 500자까지입니다(ERD). **생략하거나 `null`이면 그대로 두고, 빈 문자열(공백만 포함)이면 메모를 지웁니다**(`null`로 저장). 태그는 별도 API(`/me/places/{placeId}/tags`, 8.1 #7)입니다.
- 컬렉션 필드(`addCollectionIds` · `setCollectionIds` · `removeCollectionIds`)도 같은 이벤트로 collection에 넘깁니다(8.1 #13). 컬렉션 마이그레이션 전에는 무시합니다.

**DELETE `/saved-places` — 삭제**

```json
// 요청 본문
{ "ids": ["12", "15"] }
// 응답 204
```

- 저장 기록만 지웁니다. 공용 장소(`places`)와 일정의 장소는 지우지 않습니다.
- 지울 내 저장 장소 행을 id 순서로 잠그고(`SavedPlacePersistencePort.lockMine`, `SELECT … ORDER BY id FOR UPDATE`) 지우기 직전에 같은 트랜잭션에서 `SavedPlaceDeletingEvent`를 발행해 컬렉션 구성 장소를 먼저 정리합니다(6.3). 잠근 채로 정리하므로 그 사이에 컬렉션 담기가 이 장소를 새로 담지 못합니다(#348, 아래 collection 담기 참고). 컬렉션 담기는 같은 행을 `SavedPlaceCommandUseCase.lockMineForShare`(in-port, `FOR SHARE`)로 잠급니다. collection의 `adapter/in/event/SavedPlaceDeletingListener`가 `collection_places` 행을 지우고 `collections.place_count`를 줄입니다(`collection_places.saved_place_id`는 `ON DELETE RESTRICT`).
- **탈퇴 정리 (#357):** 익명화(`UserWithdrawnEvent`)를 `adapter/in/event/SavedPlaceWithdrawalListener`가 같은 트랜잭션에서 받아 `SavedPlaceCommandUseCase.deleteAllOf`로 그 회원의 저장 장소를 모두 지웁니다. 위 삭제와 같은 순서(`lockAllMine` id 순 잠금 → `SavedPlaceDeletingEvent` → 삭제)라 컬렉션 구성 장소가 먼저 정리되고, 사진 연결은 CASCADE로 지워져 정리 스케줄러(#307)가 사진 기록 · 파일을 지웁니다. 한 요청 개수 제한(100)은 두지 않고, 모두 잠근 뒤 1,000곳씩 나눠 이벤트 발행 · 삭제를 반복합니다(IN 목록이 JDBC 바인딩 값 상한 32,767개를 넘어 익명화가 매번 실패하지 않게). 없으면 아무것도 하지 않습니다(`SavedPlaceWithdrawalIntegrationTest`).

**저장 장소 사진 (#292):**
- SYSTEM 장소를 포함해 내가 저장한 장소라면, 장소 기본 사진(`places.image_url`)이 있어도 내 사진을 둘 수 있습니다. 화면은 내 사진(`saved.photo`)을 먼저, 없으면 기본 사진을 보여 줍니다.
- 흐름: `POST /media/presigned`(`purpose: "SAVED_PLACE"`) → 저장소 PUT → `POST /media/{id}/confirm` → `POST /saved-places/{savedPlaceId}/photos { mediaId }`(바꿀 때는 `PUT …/photos/{photoId}`).
- **지금은 장소당 1장**(`SavedPlacePhotoService.MAX_PHOTOS_PER_SAVED_PLACE`). 테이블은 `position`으로 여러 장을 담을 수 있어, 늘릴 때는 상수와 응답(`photo` → 목록)만 바꿉니다. 여러 장을 한 번에 올리는 API는 보류(#301).
- 등록은 저장 장소 행(`FOR UPDATE`)과 사진 행(media의 `ensureAttachableToSavedPlace`)을 잠근 채 확인하고 연결합니다. 오류: 404 `SAVED_PLACE_NOT_FOUND`(없거나 남의 것), media 확인 오류(404 · 400 · 409), 409 `SAVED_PLACE_PHOTO_LIMIT`, 409 `PHOTO_ALREADY_ATTACHED`.
- **주소:** 사진은 게시물 버킷에 있지만, 장소를 비공개로 하면 숨겨야 해서 응답마다 게시물 사진과 같은 서명 주소(30분 단위 서명, 1시간 유효)를 만듭니다(`SavedPlacePhotoUrls` → `MediaDownloadUseCase.savedPlacePhotoUrls`). `SAVED_PLACE`는 `FEED`와 같은 비공개 버킷(`feed-images`)입니다.
- 조회: `SavedPlaceQueryAdapter`가 `saved_place_photos` · `media_files`(업로드 확인된 사진만)를 읽습니다(6.1 조회 예외). 다른 회원의 지도에 내 사진을 보여 주는 조회는 그 조회를 만들 때 `map_visibility`(#147)를 지켜 붙입니다.
- **삭제 (#293):** 내 저장 장소 잠금(404 `SAVED_PLACE_NOT_FOUND`) → 그 장소의 사진인지(404 `SAVED_PLACE_PHOTO_NOT_FOUND`) → 연결 삭제 → media의 `MediaDeleteUseCase.deleteSavedPlacePhoto`(잠금 · 소유자 · 용도 · 사용 중 확인만 하고, **커밋된 뒤 `OrphanSavedPlacePhotoDeleter`로 저장소 파일 → 기록 순서로 삭제**). 연결이 `media_files`를 FK RESTRICT로 가리켜 연결을 먼저 지우고, media의 사용 중 확인이 SQL이라 연결은 JPA 쓰기 지연 없이 SQL로 바로 지웁니다. 사진을 바꾸려면 아래 바꾸기를 씁니다.
  - 게시물 사진 삭제(기록 삭제 → 커밋 뒤 파일 삭제)와 순서가 다른 이유: 기록을 먼저 지우면 커밋 뒤 파일 삭제가 실패했을 때 **기록 없는 파일**이 남고, 정리 스케줄러는 기록을 보고 고르므로 그 파일을 찾지 못합니다(#310 리뷰). 파일을 먼저 지우면 실패해도 기록이 '연결 없는 사진'으로 남아 다음 정리(#307)가 다시 지웁니다. 반대로 저장소 삭제 뒤 기록 삭제 · 커밋이 실패하면 파일만 없고 기록이 남는데, 다음 정리에서 없는 객체를 다시 지운 뒤(S3 호환은 성공) 기록을 맞춥니다. 그 사이 붙이면 깨진 주소가 될 수 있어 지금 규모에서는 감수합니다(media '저장 장소 사진 정리' 실패 정책). 커밋 뒤 삭제는 정리 스케줄러와 같은 코드이고, 새 트랜잭션(`REQUIRES_NEW`)에서 돌며 실패해도 응답(204 · 200)은 바뀌지 않습니다.
- **바꾸기 (#310 리뷰):** 삭제 → 등록을 따로 부르면 등록이 실패할 때 기존 사진이 이미 지워져 있어서, `replacePhoto`가 한 트랜잭션에서 처리합니다. 내 저장 장소 잠금(404) → 그 장소의 사진인지(404 `SAVED_PLACE_PHOTO_NOT_FOUND`) → 새 사진 확인 · 잠금(media `ensureAttachableToSavedPlace`) → 이미 붙은 사진이면 409 `PHOTO_ALREADY_ATTACHED`(지금 사진 포함) → 연결 행의 `media_id`를 새 사진으로 UPDATE(`SavedPlacePhotoPort.replaceMedia`, 순서 · 사진 id 유지, 지우고 넣지 않아 UNIQUE(position)에 걸리지 않음) → 기존 사진 `deleteSavedPlacePhoto`(위 삭제와 같이 커밋 뒤 파일 → 기록). 연결을 먼저 바꿔야 기존 사진이 FK RESTRICT · 사용 중 확인에 걸리지 않습니다. 커밋 전 어느 단계가 실패해도 롤백되어 기존 연결 · 기록 · 파일이 남습니다(`SavedPlacePhotoCommitIntegrationTest`).
- **연결 없이 남는 사진은 정리 스케줄러(#307)가 지웁니다.** ① 저장 장소를 지우면 연결 행만 `ON DELETE CASCADE`로 지워지고 사진 기록 · 저장소 파일은 남음 ② 업로드 · 확인까지 하고 등록하지 않은 `SAVED_PLACE` 사진은 `DELETE /media/{id}`(게시물 사진만)로 지울 수 없음 ③ 삭제 · 바꾸기 뒤 저장소 파일 삭제가 실패한 사진. 만든 지 24시간이 지나면 매일 04:00 정리에서 파일과 기록이 지워집니다(media '저장 장소 사진 정리'). 게시물 · 채팅 사진 정리는 #171입니다.
- 본문이 있는 DELETE를 쓰는 이유는 여러 개를 고른 삭제를 한 번에 처리하기 위해서입니다. Spring은 `@RequestBody`로 받습니다.

### feed
| 메서드 | 경로 | 입력 포트 · 메서드 | 비고 |
| --- | --- | --- | --- |
| GET | `/feeds?tab=following\|recommended&region=` | `FeedQueryUseCase.feed` | 로그인 필수(비로그인 401). 두 탭 모두 같음. `region`은 추천 탭만(#122) |
| GET | `/feeds/places?tab=&region=` | `FeedQueryUseCase.feedPlaces` | 로그인 필수(비로그인 401). SecurityConfig에서 `/feeds/*` 허용보다 먼저 막음 |
| GET | `/feeds/places/in-bounds?bbox=&category=` | `FeedUseCase.getFeedPlacesInBounds` | 지도 표시 범위의 게시물 장소 층(#300). 로그인 필수. 탭과 관계없이 **내가 볼 수 있는 모든 게시물**(내 글 전부 · 차단 사이 아닌 남의 전체 공개 · 팔로우한 사람의 팔로워 공개, 삭제 · 숨김 제외)에 올라간, 삭제되지 않고 범위 안에 있는 장소. 장소의 visibility는 보지 않음(#312 결정 6). `FeedPlaceQueryAdapter`가 `follows` · `user_blocks` · `places`를 읽는 SQL(6.1), 게시물 최신순 최대 500행을 장소별로 묶음. bbox 규칙은 회원 지도와 같음(common `BoundingBox`: 없음 · 형식 오류 400 `INVALID_INPUT`, 16km 초과 400 `BOUNDS_TOO_LARGE`) |
| POST | `/feeds` | `FeedCommandUseCase.write` | |
| GET · PUT · DELETE | `/feeds/{feedId}` | `FeedQueryUseCase.getDetail` / `FeedCommandUseCase.update / delete` | feedId = `feeds.public_id`. 본인 삭제는 하드 삭제(204)라 댓글 · 반응 · 사진 · 장소 연결이 CASCADE로 함께 지워짐(신고는 접수 때 스냅샷이 남음). 탈퇴 회원의 게시물은 30일 유예 뒤 소프트 삭제(`deleted_at`)하는 별도 정책(#103). 저장소 사진 파일 정리는 #171 |
| GET | `/feeds/{feedId}/cover` | `FeedCoverUseCase.coverPhotoUrl` | 대표 사진(첫 사진) 302 → 1시간 서명 주소. 상세와 같은 공개 범위(비로그인은 전체 공개만). 사진 없음 404 `FEED_PHOTO_NOT_FOUND` |
| GET | `/feeds/{feedId}/comments` | `CommentQueryUseCase.list` | 댓글 + 대댓글 일부 |
| GET | `/feeds/{feedId}/comments/{commentId}/replies` | `CommentQueryUseCase.replies` | |
| GET | `/feeds/{feedId}/comments/{commentId}` | `CommentUseCase.getThread` | 댓글 하나 (#319, 알림에서 바로 갈 때). `{ comment, reply }`: 답글이면 comment는 원래 댓글(답글 수 포함, 지웠으면 `deleted`), reply는 그 답글. 목록 · 답글 목록과 같은 기준(게시물 공개 범위, 차단 사이 작성자, 원래 댓글이 차단이면 답글도. 숨긴 댓글은 가린 모습으로 줌)으로 볼 수 없으면 404 `COMMENT_NOT_FOUND`. 다른 게시물의 댓글 번호도 404 |
| POST · PUT · DELETE | `/feeds/{feedId}/comments/**` | `CommentCommandUseCase.write / edit / delete` | |
| POST · DELETE | `/feeds/{feedId}/likes` | `FeedReactionUseCase.likeFeed / unlikeFeed` | |
| POST · DELETE | `/feeds/{feedId}/comments/{commentId}/likes` | `FeedReactionUseCase.likeComment / unlikeComment` | |
| POST · DELETE | `/feeds/{feedId}/bookmarks` | `FeedReactionUseCase.bookmark / unbookmark` | |
| GET | `/me/bookmarked-feeds?cursor=&limit=` | `FeedBookmarkQueryUseCase.getBookmarkedFeeds` | 로그인 필수. 북마크한 시각 최신순, 응답은 게시물 목록과 같음. 지금 볼 수 없는 글(삭제, 비공개 전환, 숨김, 차단, 작성자 비활성)은 빼고 북마크는 남김. 관리자가 숨긴 글은 내 글이어도 뺌. cursor는 북마크 시각과 게시물 공개 id (#420) |
| GET | `/users/{username}/feeds` | `FeedQueryUseCase.feedsOf` | |
| GET | `/search?type=post` | `FeedSearchUseCase.search` | 통합 검색 중 게시물(#369, common 5.20, 3장 '통합 검색 · 장소 검색'). 본문 · 게시물 장소 이름 키워드, 피드 목록과 같은 공개 범위. 장소 이름은 `places`를 읽으므로 `query/` 어댑터 SQL(6.1) |
| GET | `/users/{username}/places` | `FeedUseCase.getUserFeedPlaces` | 구현됨(#360). 프로필 방문 지도: 이 사람이 게시물에 올린 장소. 응답은 피드 지도와 같은 `{ place, postIds, postCount }`(장소는 최근 게시물 순, `postIds`는 최신부터). 공개 범위는 프로필 피드와 같고(본인 전부, 팔로워 PUBLIC · FOLLOWERS, 그 밖에 PUBLIC) 차단 사이면 빈 목록. 숨김 · 삭제 게시물, 삭제 · 좌표 없는 장소는 뺌. 장소의 visibility는 보지 않음(8.3 #6). 로그인 필수, 없는 아이디 404 `USER_NOT_FOUND` (`UserFeedPlacesIntegrationTest`) |

**게시물 단건 접근의 공개 범위 (이슈 #175):** 게시물 하나에 접근하는 모든 API는 같은 판정(`Feed.ensureReadable`)을 거칩니다. 상세, 댓글 · 대댓글 조회, 좋아요 · 북마크 추가와 취소, 댓글 작성 · 수정 · 삭제, 댓글 좋아요와 취소, 게시물 수정 · 삭제가 대상입니다.
- 관계(`ViewerRelation`)는 social의 `RelationQueryUseCase.relationOf`가 계산합니다. 비로그인 ANONYMOUS, 작성자 OWNER, `follows`에 행이 있으면 FOLLOWER, 그 외 OTHER입니다. 요청마다 새로 읽어서 팔로우를 끊으면 바로 반영됩니다.
- 판정 순서: 삭제됨 → 관리자 통과 → 숨김 글은 작성자만 → `Visibility.allows(관계)`. 볼 수 없으면 모두 404 `FEED_NOT_FOUND`이고, 공개 범위를 알 수 없으면 열지 않습니다.
- 반응 추가와 댓글 작성(`ensureAcceptsInteraction`)은 여기에 더해 작성자도 숨김 글에는 할 수 없습니다.
- 취소 · 수정 · 삭제도 먼저 판정합니다. 볼 수 없는 게시물에서 `LIKE_NOT_FOUND` · `COMMENT_NOT_OWNER` · `FEED_NOT_OWNER` 같은 다른 오류가 나가면 게시물이 있다는 사실이 드러나기 때문입니다.
- 그래서 게시물이 PRIVATE로 바뀌면 다른 회원이 전에 남긴 좋아요 · 북마크 · 댓글은 남고, 그 회원도 취소하거나 지울 수 없습니다.
- 목록도 같은 공개 범위 규칙을 따릅니다(#91). 목록에 보이는 게시물은 상세로 열 수 있어야 하기 때문입니다.
  - 접근: 피드 목록 · 피드 지도는 로그인 필수입니다(앱 흐름: 시작하기 → 로그인 → 피드). 비로그인은 게시물 상세(공유 링크)와 프로필 피드만 볼 수 있습니다.
  - 모든 목록은 삭제 · 숨김 게시물을 뺍니다. 숨김 게시물은 작성자도 목록에서는 보이지 않고 상세로만 볼 수 있습니다(목록에 숨김 표시 UI가 없음).
  - 팔로잉 탭: 삭제 · 숨김을 제외한 내 게시물 전부 + 팔로우한 사람의 PUBLIC · FOLLOWERS. 팔로우 목록은 social의 `RelationQueryUseCase.getFollowingIds`로 받고, feed는 `follows` 테이블을 읽지 않습니다(6.1).
  - 추천 탭: 다른 사람의 PUBLIC만. 처음 보는 사람의 글을 발견하는 탭이라 팔로워 공개 글은 팔로잉 탭에서만 보입니다(`_local/algorithm-plan.md` 6단계, 프론트 mock과 같음). 내 장소 취향(#595)이 있으면 취향 글과 탐색 글을 3 : 2로 섞습니다(#602, 위 '추천 탭: 취향 · 탐색 섞기').
  - 프로필 피드: `relationOf`로 관계를 구한 뒤 `Visibility.allows`가 허용하는 공개 범위만(본인은 삭제 · 숨김을 제외한 전체, 팔로워 PUBLIC · FOLLOWERS, 그 외와 비로그인 PUBLIC). 컬렉션 탭과 같은 방식입니다.
  - 피드 지도: 탭과 같은 기준. SQL이 `query/FeedPlaceQueryAdapter`에 있어 `follows`를 읽기 전용으로 JOIN합니다.
  - 프로필 방문 지도(#360): 프로필 피드와 같은 공개 범위를 서비스가 골라 `FeedPlaceQueryAdapter`에 넘깁니다. 차단 사이면 쿼리 없이 빈 목록입니다.
  - 피드 지도 응답은 프론트 `FeedPlaceDto` 모양입니다(#208): `{ place, postIds, postCount }`. `postIds`는 게시물 응답의 `id`와 같은 게시물 공개 id(UUID)이고, `place`는 `PlaceDto` 모양(공개 장소만이라 `visibility`는 항상 `PUBLIC`, 장소 상세에만 있는 설명 · 대표 사진 · 영업시간은 `null`)입니다.
- 게시물 응답은 프론트 `PostDto` 모양입니다(#206). 목록 · 상세 · 작성 · 수정 · 프로필 피드가 같은 `FeedResponse`를 씁니다.
  - 컨트롤러가 `FeedUseCase`로 볼 수 있는 게시물을 받은 뒤, `FeedViewUseCase`로 화면용 정보를 붙입니다. 공개 범위 검사는 앞 단계에서 끝나고 이 단계는 붙이기만 합니다.
  - 다른 모듈 테이블은 `query/FeedViewQueryAdapter`의 SQL로 읽습니다(6.1). 작성자는 `users`, 사진은 `media_files.storage_key`(서비스가 서명 주소로 바꿈, #231), 장소는 `places`, 좋아요 · 북마크 여부는 `feed_likes` · `feed_bookmarks`입니다. 목록이어도 종류별로 한 번씩 IN 조회해서 쿼리 수가 게시물 수와 무관합니다.
  - 작성자는 `author.id = users.public_id`이고 내부 순번 `userId`는 내보내지 않습니다. 표시 이름(`nickname`)은 이름 ?? 아이디로 프로필 응답과 같습니다.
  - 사진은 확인이 끝난 것(`UPLOADED` · `PROCESSED`)만 `sort_order` 순서로 냅니다. 장소는 삭제된 것을 빼고, 비공개 장소는 그 장소의 주인이 볼 때만 냅니다.
  - 사진별 장소는 아직 저장하지 않습니다(`feed_places`는 게시물 단위, #155). 장소가 1개면 모든 사진의 `placeId`에 그 장소를 넣고, 여러 개면 `null`입니다.
  - 게시물 `id`는 `public_id`(UUID)입니다(#200). 경로의 공개 id는 `FeedAccessQueryUseCase.idOf`가 내부 id로 바꾸고(형식이 틀리거나 없으면 404 `FEED_NOT_FOUND`), 안에서는 지금처럼 내부 id로 처리합니다. DM 게시물 첨부와 신고(게시물)도 같은 in-port로 바꿉니다.
  - **신고용 게시물 모습 (#362):** `FeedEvidenceQueryUseCase.evidenceOf(feedId)`가 작성자 · 본문 · 사진과 텍스트 항목(보이는 순서, 1부터 번호, 사진 id · 한마디)을 `FeedEvidence`로 줌. `fullText()`는 본문 뒤에 `[사진 1] 한마디` · `[텍스트 2] 내용` 줄을 이은 글(신고 스냅샷 text용), `mediaFileIds()`는 사진 기록용. 없거나 삭제된 게시물은 빈 값, 숨김 게시물은 그대로(볼 수 있는지는 `isReadableBy`). 다른 모듈이 받는 DTO라 feed 도메인 타입 없이 자체 `Kind`(PHOTO · NOTE)를 씀. 신고 쪽이 `feeds.content`를 직접 읽으면 #308 이후 한마디 · 텍스트가 스냅샷에서 빠져서 이 in-port로 바꾸도록 요청함
  - 목록(추천 · 팔로잉 · 프로필) 순서는 (작성 시각, 공개 id) 내림차순이고, 다음 페이지는 `(created_at, public_id) < (cursor)` 묶음 비교(native SQL)입니다. 숫자 id cursor는 번호 차이로 볼 수 없는 글의 개수와 전체 게시물 수가 드러나서 바꿨습니다(#200). `FeedCursor`가 두 값을 base64url 문자열로 만들고, 첫 페이지는 어댑터가 아주 먼 미래 값을 넣어 같은 조건 하나로 읽습니다(`cursor IS NULL OR …`는 인덱스를 잘 못 탐). 인덱스는 V42의 부분 인덱스 2개(전체 · 회원별, 삭제 · 숨김 제외)이고, 같은 V42에서 `feeds.created_at` 기본값을 `clock_timestamp()`로 바꿨습니다(한 트랜잭션에서 SQL로 넣은 글의 시각이 같아지지 않게).
- 댓글 응답은 프론트 `CommentDto` 모양입니다(#207). 목록 · 대댓글 · 작성 · 수정 응답에 `author`(게시물 응답과 같은 작성자 요약)와 `postId`를 담고, 내부 순번 `userId`는 내보내지 않습니다. 작성자는 `CommentViewUseCase`가 `FeedViewQueryPort.findAuthors`로 한 번에 조회합니다.
- 관리자가 숨긴 댓글(#233)은 목록 · 답글 · 댓글 하나 조회에서 빼지 않고 `hidden: true`로 자리를 남깁니다. 작성자 본인과 관리자가 아니면 `author` · `content`가 `null`이고 `likeCount`는 0입니다(`Comment.isMaskedFor`). 숨긴 댓글의 답글은 그대로 보이고, 새 답글 · 좋아요 · 수정은 400 `COMMENT_HIDDEN`, 작성자 삭제는 됩니다. 숨김 + 삭제면 삭제 표시가 우선입니다. `replyCount`와 `commentCount`는 숨김을 포함하고 삭제를 뺍니다.
- 최상위 댓글 목록은 `sort`로 정렬을 고릅니다(#225): `oldest`(기본, `id ASC`, 다음 페이지 = `id > cursor`) · `newest`(`id DESC`, `id < cursor`). 그 밖의 값은 400 `INVALID_COMMENT_SORT`. 답글은 항상 오래된순입니다. 정렬만 다르고 조건이 같아 비용 차이가 없습니다.
- 화면 숫자(#184): 프로필 "게시물 N"(`users.feed_count`)은 user 모듈 숫자라 feed가 게시물 작성 · 본인 삭제 · 공개 범위 변경 때 `UserCounterUseCase`로 +1 · -1을 요청합니다(feed → user, 6.2). 삭제되지 않은 게시물 중 **나만 보기(PRIVATE)와 관리자 숨김을 뺀 것**을 셉니다(#233, 다른 사람에게 보이지 않는 글 수가 드러나지 않게). 셀지는 `Feed.countsInProfile()`이 정하고, 공개 범위를 나만 보기 ↔ 그 밖으로 바꾸면 수정 때 -1 · +1 합니다. 관리자가 숨기면 -1, 해제하면 +1 합니다(나만 보기 글은 변화 없음). `V202612040033`이 이미 숨겨진 게시물만큼 기존 값을 맞춥니다. 피드 카드 "댓글 N개"(`commentCount`)는 게시물과 같은 feed 모듈이라 `FeedViewQueryAdapter`가 보여 줄 때 셉니다(삭제 제외, 숨김 · 답글 포함, 페이지마다 `GROUP BY` 한 번). `feeds.comment_count` 컬럼은 쓰지 않습니다. `comments`에는 V27에서 `(feed_id, id)` · `(parent_id, id)` 인덱스를 추가했습니다.

### collection
| 메서드 | 경로 | 입력 포트 · 메서드 | 비고 |
| --- | --- | --- | --- |
| GET · POST | `/collections` | `CollectionQueryUseCase.myCollections` / `CollectionCommandUseCase.create` | 구현됨(#283). 둘 다 프론트 `CollectionDto`(`isMine=true`), 로그인 필요. GET: 내 컬렉션을 공개 범위와 관계없이 내가 정한 순서(`sort_order, id`, #584), 삭제 · 관리자 숨김은 뺌(내 프로필 컬렉션 탭과 같은 `CollectionQueryAdapter` SQL). POST: 201, 빈 무료 컬렉션(`place_count=0`). 이름만 필수(앞뒤 공백 제거, 30자 · 설명 200자, 코드 포인트), `visibility` 기본 `PRIVATE`, `pinColor` 기본 `GREEN`(DB `pin_color`), `is_listed=true`(ERD 기본값), 빈 설명은 null. 표지는 첫 장소 사진이고, 직접 고른 표지(`cover_media_id`)는 표지 지정 작업에서 media 서명 주소와 함께 읽음. 400 `NO_TITLE` · `TITLE_TOO_LONG` · `DESCRIPTION_TOO_LONG` · `INVALID_VISIBILITY` · `INVALID_PIN_COLOR`. `price` 누락·null은 무료. 정수만 허용하고 500~50,000원·100원 단위가 아니면 400 `INVALID_COLLECTION_PRICE`. 유료는 활동 중 승인 크리에이터만(`SellerQueryUseCase.lockEligibility`, 아니면 403 `CREATOR_SELLING_NOT_ALLOWED`)이고 PUBLIC이어야 함(아니면 400 `PAID_COLLECTION_REQUIRES_PUBLIC`). 유료 생성 직후 `sale_enabled=false`, 응답 `saleStatus=PAUSED`. 카드에 `saleStatus`(`FREE`·`PAUSED`·`ON_SALE`)를 넣고 `isPurchased`는 카드 응답의 현행 동작은 common 5.22 참조 |
| GET | `/collections/discover` | `CollectionQueryUseCase.discover` | `is_listed`, PUBLIC |
| GET · PUT · DELETE | `/collections/{collectionId}` | `CollectionQueryUseCase.getDetail` / `CollectionCommandUseCase.update / delete` | 구현됨(#286). **GET**: 로그인 없이 열 수 있음(SecurityConfig `GET /collections/*` 허용, 비로그인은 PUBLIC만). 프론트 `CollectionDetailDto`. `CollectionAccessPolicy`(공개 범위 · `relationOf` 관계 · 관리자 숨김 · 가격 · 구매) → FULL / PREVIEW(앞 2곳 + `lockedPlaceCount`) / NONE(404 `COLLECTION_NOT_FOUND`). 소유자는 비공개 · 숨김 · 유료여도 전체. 없음 · 삭제 · 형식이 틀린 id · 소유자가 ACTIVE가 아님 · 공개 범위 밖 · 차단 사이 · 숨김(소유자 제외)은 모두 404. 장소는 `sort_order` 순, 삭제된 장소와 남이 직접 추가한 비공개 장소는 뺌(#283 표지와 같은 기준), `savedByMe`는 보는 사람의 `saved_places`, `businessHours`는 null. 상세 `isPurchased`와 `purchaseId`는 본인 활성 구매, `canPurchase`는 현재 요청자의 판매·구매 자격 판정 (common 5.22). 유료 비소유자는 공개 적격 장소(삭제되지 않고 PUBLIC) 최대 2곳과 `lockedPlaceCount`만 받고, 잠긴 장소의 id·이름·주소·좌표·사진·마커는 응답에 없음. 그 표지는 미리보기 장소 사진 또는 null. 응답 `saleStatus`는 가격이 없으면 `FREE`, 판매 조건(판매 자격·PUBLIC·숨김 아님·공개 적격 장소 3곳 이상·`sale_enabled`)을 모두 만족하면 `ON_SALE`, 그 외 유료는 `PAUSED`. **PUT**: 여러 항목을 함께 바꾸므로 PUT(한 항목만 바꾸는 API만 PATCH). `isListed` · `title` · `description` · `visibility` · `pinColor` · `pinIcon` 중 보낸 것만 바꾸고 null은 그대로, 설명 · 핀 아이콘은 빈 문자열이면 지움. 검증은 생성과 같고 핀 아이콘 30자(400 `PIN_ICON_TOO_LONG`). 관리자 숨김은 소유자도 400 `COLLECTION_HIDDEN`. `price` 누락은 기존 가격 유지, `price=null`은 무료 전환, 유효 정수는 가격 설정·변경(생성과 같은 검증·자격). `saleStatus`는 생략하면 그대로, `PAUSED`는 판매 중지(가격 유지), `ON_SALE`은 판매 시작·재개. 무료에 판매 상태를 보내거나 `FREE`를 요청하면 400 `INVALID_COLLECTION_SALE_STATUS`. 시작·재개와 가격 설정은 판매 자격이 필요하고, 시작·재개·판매 유지에는 공개 적격 장소 3곳 이상이 필요(아니면 409 `COLLECTION_NOT_READY_FOR_SALE`). 장소 잠금이 55P03(NOWAIT)이면 409 `COLLECTION_SALE_CONFLICT`. 조건이 다시 맞아도 자동 재개하지 않음. `isListed`는 판매 상태와 별개. `removePlaceIds`(장소 공개 id)는 컬렉션에서 빼고 저장 장소는 남김(#288): 컬렉션 값을 저장(flush)한 뒤 `CollectionQueryPort.findItemIds`로 구성 행 id를 찾고 `CollectionPlaceCommandPort.deleteItems`가 행 삭제와 `place_count` 감소를 한 문장으로 처리. 담기지 않은 장소 · 형식이 틀린 id는 건너뛰고(오류 아님), 숨김 · 입력 오류 · 남의 것이면 장소도 빼지 않음. `sort_order`는 당기지 않음(앞 2곳 미리보기는 순서만 봄). `place_count`는 SQL로만 바꾸므로 `CollectionJpaEntity`에서 `updatable = false`(JPA 수정이 옛 값으로 되돌리지 않게). 이 수정·삭제 요청은 버전 스냅샷을 만들지 않음. 스냅샷 저장은 아래 `CollectionVersionService`(구매 승인 때만)이고, 소유자는 버전 목록·상세 API(#290·#291)로 읽음. **DELETE**: 204, `deleted_at` 소프트 삭제. `collection_places` · 저장 장소는 남김(저장 장소 출처 refId는 기존 `deleted_at` 조건으로 감춰짐). 숨김 컬렉션도 소유자는 삭제 가능. 수정 · 삭제 공통: 행 잠금(`SELECT … FOR UPDATE`)으로 읽고 바꿀 수 있는 값만 반영(삭제된 컬렉션을 수정이 되살리지 않게), 남의 것은 상세와 같은 기준으로 볼 수 있으면 403 `COLLECTION_NOT_OWNER`, 볼 수 없으면 404. 응답 카드(`CollectionDto`)에 `isListed` · `pinIcon`을 추가함(목록 · 생성 포함) |
| POST | `/collections/{collectionId}/items` | `CollectionCommandUseCase.addPlaces` | 구현됨(#287). 컬렉션 상세의 "장소 추가" 버튼용(#146 화면 작업). 본문 `{"placeIds":["<장소 공개 id>"]}`, 200 `CollectionDto`(PUT과 같음), 로그인 필요. 소유자가 내 지도에 저장한 장소(삭제된 장소 제외)만 담고, 하나라도 아니면(형식이 틀린 id 포함) 아무것도 담지 않고 400 `PLACE_NOT_SAVED`. 이미 담긴 장소는 건너뜀(다시 보내도 결과 같음). 새 장소는 보낸 순서대로 맨 뒤 `sort_order`, 넣은 수만큼 `place_count` 증가. 빈 목록 400 `NO_PLACE_SELECTED`, 중복 제외 100곳 초과 400 `TOO_MANY_PLACES`(저장 장소 API와 같은 상한). 권한 · 잠금은 PUT과 같음(남의 것 403/404, 숨김 400 `COLLECTION_HIDDEN`). 저장 장소 조회(`saved_places` · `places`)는 `CollectionQueryAdapter.findSavedPlaces`에서 읽기만 하고 잠그지 않음(6.1). **동시성(#348):** 읽은 저장 장소 행을 savedplace in-port `SavedPlaceCommandUseCase.lockMineForShare`(`ORDER BY id FOR SHARE`, 부르는 쪽 트랜잭션 필수 `MANDATORY`)로 먼저 잠근 뒤 컬렉션을 잠금. 다른 모듈 테이블을 collection이 직접 잠그지 않으려고 테이블 주인인 savedplace에 맡김(6.1 · 6.2). 읽은 뒤 잠그기 전에 지워진 저장 장소는 잠금이 돌려주지 않으므로 저장하지 않은 장소로 봄. 저장 장소 삭제와 같은 순서(저장 장소 → 컬렉션)라 교착이 없고, 삭제가 먼저면 담기는 기다렸다가 400 `PLACE_NOT_SAVED`, 담기가 먼저면 삭제가 기다렸다가 방금 담긴 구성 행까지 정리함(FK 위반 500 없음). 오류 우선순위는 그대로(컬렉션 404 · 403 · 숨김 → `PLACE_NOT_SAVED`). `CollectionAddSavedPlaceDeleteConcurrencyIntegrationTest`로 확인. API 통합 테스트는 `CollectionPlaceItemsIntegrationTest`(순서 바꾸기 포함, #146). 저장 장소 API의 `collectionIds`(찜콩하면서 담기, 8.1 #13)는 별도 작업이라 여전히 400 `COLLECTION_LINK_NOT_SUPPORTED` |
| PUT · DELETE | `/collections/{collectionId}/items/{itemId}` | `CollectionCommandUseCase.updateItem / removeItem` | 수정할 컬럼 없음 (8.1 #6) |
| PUT | `/collections/{collectionId}/items/reorder` | `CollectionCommandUseCase.reorderPlaces` | 구현됨(#289). 컬렉션 상세에서 소유자가 끌어서 순서를 바꾼 뒤 "위치 변경 완료"로 저장(#146 화면 작업). 본문 `{"placeIds":["<장소 공개 id>"]}`, 200 `CollectionDto`(표지는 순서상 첫 사진이라 바뀔 수 있음). 순서 계산은 `CollectionPlaceOrder`(순수 함수): 보낸 장소를 보낸 순서대로 앞에, **보내지 않은 장소는 기존 순서대로 뒤에** 붙임(상세에 안 보이는 삭제된 장소 · 남의 비공개 장소는 요청에 들어올 수 없어서). 컬렉션에 없는 장소 · 형식이 틀린 id · 중복은 건너뜀. `sort_order`를 0부터 다시 매기고 순서가 그대로면 저장하지 않음, `place_count`는 그대로. 빈 목록 400 `NO_PLACE_SELECTED`. 권한 · 잠금은 PUT과 같음(남의 것 403/404, 숨김 400 `COLLECTION_HIDDEN`). 유료 컬렉션은 앞쪽 공개 적격 장소가 미리보기라 미리보기 장소도 바뀜. 이 HTTP 경로는 버전 스냅샷을 만들지 않음(스냅샷 저장은 아래 `CollectionVersionService`, 조회는 #290·#291) |
| PUT | `/collections/{collectionId}/rating` | `CollectionRatingUseCase.rate` | 구현됨. 로그인 · CSRF(`GET /collections/*`만 공개라 이 경로는 로그인 필요). 본문 `{score}`는 1~5 정수(`4.0` 허용, `4.5`는 400 `INVALID_RATING`). 환불되지 않은 활성 구매만(403 `RATING_REQUIRES_PURCHASE`), 무료는 400 `RATING_PAID_ONLY`. 없거나 삭제됐거나, 숨김인데 구매가 없으면 404 `COLLECTION_NOT_FOUND`. 컬렉션당 회원 하나(`collection_ratings`)이고 다시 보내면 점수와 `updated_at`만 바꿈. 응답 `{score, ratingAverage, ratingCount, salesCount}`. 평균 · 인원 · 판매 수는 저장 카운터가 아니라 `collection_ratings`와 `collection_purchases.status = 'ACTIVE'`를 그 자리에서 셈. 카드 · 검색 · 프로필 · 상세 · 관리자 목록이 같은 값을 씀. 상세 `myRating`은 활성 구매가 있을 때만 그 회원의 점수. 환불 완료(`PurchaseGrantService.refundByPayment`, 이미 환불된 재요청 포함)가 그 회원의 별점을 지움. 별점 쓰기는 컬렉션 행을 잠근 뒤 활성 구매 행을 잠그고, 환불은 구매 행만 잠근 뒤 별점을 지움 |
| GET | `/collections/{collectionId}/versions`, `/{versionNo}` | `CollectionVersionQueryUseCase.versions / version` | 구현됨(#290 · #291, `CollectionVersionController`). **소유자 전용**, 로그인 필수(`/collections/*` 한 단계만 공개라 하위 경로는 401). 목록은 `collection_versions`만 읽어 최신 번호부터(페이지 없음), 상세는 `(collection_id, version_no)`로 찾아 장소를 `position` 순으로. 컬렉션은 상세와 같은 `findDetail`(삭제 · 소유자 비활성 → 404)로 찾고, 남의 것이면 `CollectionAccessPolicy`로 볼 수 있을 때만 403 `COLLECTION_VERSIONS_OWNER_ONLY`, 아니면 404(수정 API와 같은 기준). 구매자도 소유자가 아니면 403이고 자기 구매 버전은 `/me/purchases/{id}/snapshot`으로 봄. 관리자 숨김 · 무료 전환이어도 소유자는 예전 버전을 봄. 번호는 1 이상 정수의 표준 표기만(아니면 없는 번호와 같게 404 `COLLECTION_VERSION_NOT_FOUND`). 응답은 common 5.22 |
| PUT | `/collections/reorder` | `CollectionCommandUseCase.reorderCollections` | 구현됨(#584). 컬렉션 탭 · 내 프로필 컬렉션 탭에서 소유자가 끌어서 바꾼 순서를 저장. 본문 `{"collectionIds":["<컬렉션 공개 id>"]}`, 200 새 순서의 내 목록(`GET /collections`와 같은 `CollectionDto[]`). 순서 계산은 `CollectionOrder`(순수 함수, 장소 순서 `CollectionPlaceOrder`와 같은 규칙): 보낸 컬렉션을 보낸 순서대로 앞에, **보내지 않은 컬렉션은 기존 순서대로 뒤에**(관리자 숨김 컬렉션은 목록에 안 보여 보통 요청에 없으므로 맨 뒤로 가고, 숨김이 풀리면 맨 아래에 보임. id를 직접 보내면 다른 컬렉션처럼 그 자리로 옮김). 내 것이 아닌 컬렉션 · 삭제된 컬렉션 · 형식이 틀린 id · 중복은 건너뜀. 내 삭제되지 않은 컬렉션을 id 순서로 모두 잠근 뒤(`FOR UPDATE`, 동시 요청끼리 덮어쓰지 않게) `sort_order`를 0부터 다시 매기고, 순서가 그대로면 저장하지 않음. `updated_at`은 바꾸지 않음. 빈 목록 · 본문 없음 400 `NO_COLLECTION_SELECTED`. 경로가 `PUT /collections/{collectionId}`와 겹치지만 Spring은 고정 경로를 먼저 고름. **`sort_order`(V202612082100):** 기존 컬렉션은 이전에 보이던 순서(최근에 만든 순)대로 회원별 0부터 채워 배포 뒤에도 순서가 같음. 새 컬렉션은 기본값 `collections_sort_order_seq`(모든 회원이 함께 쓰는 시퀀스)로 맨 아래에 붙음. 시퀀스는 지금까지 만든 컬렉션 수보다 큰 값에서 시작해 늘기만 하므로, 순서 바꾸기가 매기는 번호(0 ~ 회원의 컬렉션 수 - 1)보다 항상 큼. JPA는 이 컬럼을 쓰지 않음(`insertable · updatable = false`). 통합 테스트 `CollectionOrderIntegrationTest`, 동시 요청은 `CollectionReorderConcurrencyIntegrationTest`(둘째 요청이 잠금에서 기다렸다가 커밋된 순서 기준으로 처리) |
| GET | `/users/{username}/collections` | `CollectionQueryUseCase.collectionsOf` | 구현됨. 프론트 `CollectionDto` 배열, 주인이 정한 순서(#584, 내 목록과 같은 SQL). 본인은 모든 공개 범위, 다른 회원은 `RelationQueryUseCase.relationOf`로 구한 관계에서 `Visibility.allows`가 허용하는 것만(팔로워는 PUBLIC · FOLLOWERS, 그 외 PUBLIC). 차단 사이(양방향)면 `BLOCKED`라 오류 없이 빈 목록(프로필 게시물 탭과 같음, #179). 삭제 · 관리자 숨김은 본인에게도 숨김. 표지가 없으면 보는 사람이 볼 수 있는 첫 장소 사진. 소유자는 프로필과 같은 기준(ACTIVE만, 그 외 404 `USER_NOT_FOUND`), 로그인 필요(이유는 `/users/{username}`과 같음). 프로필·목록 카드의 `isPurchased`는 현재 false 고정. 본인 활성 구매 여부는 상세에서 제공합니다. `isLocked`는 유료·남의 것·미구매. 유료 비소유자 카드의 `placeCount`·표지는 공개 적격 장소 기준이고 표지 사진이 없으면 null (#352) |
| GET | `/search?type=collection` | `CollectionSearchUseCase.search` | 통합 검색 중 컬렉션(#368, common 5.20, 3장 '통합 검색 · 장소 검색'). 제목 오타 · 자동완성 · 초성 · 입력 도중 받침(#410), `collectionsOf`와 같은 공개 범위 + 탐색 비노출(`is_listed = false`) 제외. 카드의 가격·판매 상태·유료 미리보기 표지는 컬렉션 카드와 같음 (#352) |
| GET | `/me/purchases`, `/me/purchases/{purchaseId}` | `PurchaseQueryUseCase.myPurchases / getPurchase` | |
| GET | `/me/purchases/{purchaseId}/snapshot` | `PurchaseQueryUseCase.snapshot` | 본인 활성 구매의 스냅샷 조회, 열람 기록 없음 (5.2.5) |
| POST | `/me/purchases/{purchaseId}/snapshot/open` | `PurchaseQueryUseCase.openSnapshot` | 구매자 최초 열람 기록 (5.2.5) |
| POST | `/purchases/{purchaseId}/refunds` | `PurchaseRefundUseCase.requestRefund` | 후속 설계, #440 경로에 포함되지 않음 |

**DB 맞추기 (V52, #283):** `V19__create_collections.sql`은 이전 JPA 엔티티를 기준으로 만들어 ERD(erdcloud `collections`)와 달랐습니다. 적용된 V19는 고치지 않고 `V52__align_collections_with_erd.sql`로 맞췄습니다.

| 항목 | V19 | ERD (V52 후) |
| --- | --- | --- |
| 소유자 | `user_id` | `owner_id` (FK → users) |
| 제목 | `VARCHAR(100)` | `VARCHAR(50)` (넘는 기존 값은 50자로 자름). 앱 규칙은 30자 |
| 공개 범위 | `VARCHAR(20)` 기본 `PUBLIC` | `VARCHAR(10)` 기본 `PRIVATE` |
| 탐색 노출 | `is_listed` 기본 `FALSE` | 기본 `TRUE` |
| 핀 | `pin_style` 기본 `LIME` | `pin_color VARCHAR(10)` 기본 `GREEN` (CHECK `LIME` · `GREEN` · `BROWN`은 ERD에 없어 프론트 값으로 둠), `pin_icon VARCHAR(30)` 추가 |
| 표지 | `cover_image_url TEXT` | `cover_media_id` (FK → media_files). 기존 주소 값은 버림 |
| 고정 | `is_pinned` | 없음 (삭제) |

기존 행의 공개 범위 · 노출 · 핀 색 값은 바꾸지 않고 기본값만 바꿨습니다. savedplace의 `SourceVisibilitySql`은 게시물(`user_id`)과 컬렉션(`owner_id`)의 작성자 컬럼이 달라져 `feedReadableBy` · `collectionReadableBy`로 나눴습니다.

**유료 판매와 스냅샷 (#352, #440).** 판매용 버전 저장은 #352에서 구축했고, 구매 스냅샷 조회와 결제·구매 권한 연결은 5.2.4~5.2.5를 따릅니다. 환불 신청·관리자 처리와 실제 정산 마감은 5.2.5~5.2.6을 따릅니다. 소유자용 버전 목록·상세 API는 #290 · #291에서 구현했습니다(3장 표).

- 판매 자격은 creator 공개 포트 `SellerQueryUseCase.lockEligibility`입니다. 회원 ACTIVE와 크리에이터 APPROVED를 회원 → 크리에이터 순으로 잠그고, 그 다음 컬렉션을 잠급니다. 프론트는 `GET /me/creator`의 `status === APPROVED`로 가격·판매 버튼을 엽니다.
- 가격은 null(무료) 또는 500~50,000원, 100원 단위 정수입니다. 유료 컬렉션은 PUBLIC입니다(`ck_collections_paid_public`). `sale_enabled`는 판매 의사와 조건 충족을 저장하고, 응답 `saleStatus`는 위 표의 계산값입니다. `isListed`와는 별개입니다.
- 판매 시작·재개는 자격과 공개 적격 장소 3곳 이상이 필요합니다. 공개 적격은 삭제되지 않고 좌표가 비어 있지 않은 PUBLIC 장소입니다(`collection_public_place_count` · `collection_lock_public_places` · `CollectionQueryAdapter.PUBLIC_ORDERED_PLACES`). 회원 비활성, 크리에이터 승인 상실, 장소 비공개·삭제, 숨김·컬렉션 삭제로 조건이 깨지면 DB 트리거 또는 같은 트랜잭션에서 `sale_enabled=false`가 됩니다. 조건이 복구돼도 자동으로 다시 켜지 않습니다.
- Flyway: `V202612040933__add_collection_sale_enabled.sql`, `V202612041000__add_collection_version_snapshots.sql`, `V202612080010__add_collection_version_place_images.sql`(사진), `V202612080020__reject_empty_place_locations.sql`(빈 좌표). ERDCloud 원본은 이 변경에 대해 확인하지 않았고, 기준은 이 DDL과 JPA 매핑입니다.
- `collection_versions` · `collection_version_places`는 추가만 가능합니다(UPDATE·DELETE 트리거). 장소 행은 이름·주소·좌표·카테고리, `detail_snapshot`(phone·description·businessHours만), 사진 `image_url`과 `image_media_id`를 복사합니다(#352). `image_media_id`는 `media_files` FK `ON DELETE RESTRICT`라 구매 버전이 쓰는 미디어 행은 지워지지 않습니다. 원본 장소의 미디어 행이 이미 없으면 id는 null로, 사진이 없으면 둘 다 null로 저장합니다. fingerprint는 SHA-256 v2(사진 주소 포함)이고, 최신 버전과 같으면 행을 재사용합니다. v1으로 만든 버전은 v2와 맞지 않으므로 배포 뒤 첫 구매는 사진이 담긴 새 버전을 만듭니다.
- `CollectionVersionService.createOrReuse`는 구매 확정 트랜잭션용입니다. HTTP·스케줄러는 호출하지 않습니다. 판매 중이 아니면 내부 오류 `COLLECTION_NOT_ON_SALE`입니다. 좌표가 SQL NULL이면 `COLLECTION_SNAPSHOT_LOCATION_INVALID`로 실패하고 버전 행은 남지 않습니다. `(0, 0)`은 정상 좌표입니다. 빈 좌표(`POINT EMPTY`)는 `ck_places_location_not_empty`가 새로 저장하지 못하게 막고, 예전 행은 공개 적격에서 빠져 스냅샷에 들어가지 않습니다. 그 CHECK는 빈 좌표 행이 이미 있는 DB에서는 `NOT VALID`로 남아 배포를 멈추지 않습니다. 저장된 버전은 소유자 전용 목록·상세 API(#290·#291, `CollectionVersionQueryService`)로 읽기만 합니다.
- 저장 장소 출처는 컬렉션에서 장소를 빼거나 컬렉션을 지워도 `saved_places` 행을 지우지 않습니다. 삭제된 컬렉션 출처는 기존 `deleted_at` 조건으로 가립니다.
- **탈퇴 정리 (#357):** 익명화(`UserWithdrawnEvent`)를 `adapter/in/event/CollectionWithdrawalListener`가 같은 트랜잭션에서 받아 `CollectionCommandUseCase.deleteAllOf`로 그 회원의 삭제되지 않은 컬렉션을 id 순으로 잠그고(`findAllActiveByOwnerForUpdate`) 모두 소프트 삭제 · 판매 중지합니다(`DELETE`와 같은 `Collection.delete`). 판매한 컬렉션도 같고, 구매 행은 그대로라 구매자는 스냅샷을 계속 봅니다(위 '회원 탈퇴 결정'). 이미 지운 컬렉션은 건너뜁니다. 구성 장소는 savedplace가 저장 장소를 지울 때 `SavedPlaceDeletingListener`가 정리하므로 두 리스너의 순서는 상관없습니다(`CollectionWithdrawalIntegrationTest`).

### plan
**현재 구현 (#342, common 5.19).** 일정 편집을 단순화한 프론트 9.3의 계약을 따릅니다. 장소 목록은 항목별 API 대신 `PUT`으로 통째로 저장하고, 방문은 항목별 `PATCH` 대신 방문 기록 한 번으로 처리합니다.

| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| GET · POST | `/plans` | `PlanQueryUseCase.myPlans` / `PlanCommandUseCase.create` |
| GET · PUT · DELETE | `/plans/{planId}` | `PlanQueryUseCase.getDetail` / `PlanCommandUseCase.update`(제목 · 날짜 · 장소 목록 · 상태) / `delete` |
| POST | `/plans/{planId}/visits` | `PlanCommandUseCase.recordVisits` (처음 기록 · 다녀온 일정 고치기. 기록한 뒤의 장소 목록을 순서대로 받음) |

- 저장: `V55__create_plans.sql`(`plans` · `plan_items`). 예약 · 일정 공유 테이블은 만들지 않았고, 그 JPA 엔티티(`PlanItemReservationJpaEntity` · `PlanShareJpaEntity`)는 쓰지 않습니다.
- 장소 확인은 `PlaceLinkUseCase.resolveLinkable`(plan → place), 내 지도 방문 완료는 `SavedPlaceCommandUseCase.markVisited`(plan → savedplace, 같은 트랜잭션, 저장한 장소만).
- **날짜 바꾸기 (#495):** `Plan.changeDate`가 다녀온 일정은 막고(409 `PLAN_DONE`), 같은 날짜면 아무것도 바꾸지 않습니다. 바뀌면 `plans.date_changed_at`을 남기고(일정 알림이 '알릴 시각 뒤에 옮긴 일정'을 거름), 저장 뒤 같은 트랜잭션에서 `PlanDateChangedEvent`를 발행해 notification의 `PlanDateChangedListener`가 그 일정의 일정 알림을 지웁니다(6.4). 지워야 `ux_notifications_once`에 막히지 않고 새 날짜에 다시 알립니다.
- 탈퇴 익명화(`UserWithdrawnEvent`)를 `PlanWithdrawalListener`가 받아 그 회원의 일정 · 장소를 지웁니다(동기 · 같은 트랜잭션, 여러 번 불려도 같음). 일정은 본인만 보는 개인 데이터라 남기지 않습니다.
- 장소 목록 저장은 `PlanPersistenceAdapter.update`가 ① 빠진 항목 DELETE(바로 실행) ② 남은 항목 수정 ③ 새 항목 INSERT 순서로 합니다. JPA는 flush할 때 INSERT를 DELETE보다 먼저 보내므로, 같은 요청에서 뺐다가 다시 넣은 장소가 `UNIQUE(plan_id, place_id)`에 걸리지 않게 하려는 것입니다.
- 화면은 `PlanQueryAdapter`가 `places`를 JOIN해 읽습니다(6.1). 장소는 삭제되지 않았고 공개이거나 내가 만든 것만 보여 줍니다(넣을 때와 같은 기준).

동선 추천(#395)은 `PlanRouteController` → `PlanRouteUseCase.suggest`입니다(`GET /plans/{planId}/route-suggestion`, common 5.19). 이전 설계의 `POST /route-optimizations` 대신 GET으로 만들었습니다. DB를 바꾸지 않고 저장된 일정만 보고 계산하기 때문입니다. `PlanRouteService`가 `PlanQueryPort`로 일정을 읽고, route의 `TravelTimeQueryUseCase.matrix`로 이동 시간 표를 받아 `TravelTimeTable`(plan VO)로 바꾼 뒤 `VisitOrderOptimizer`(plan policy)를 부릅니다(5.1.1).

아래는 이전 설계의 API로, **만들지 않았습니다**(2차 · 보류).

| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| POST | `/plans/{planId}/route-preview` | `PlanRouteUseCase.preview` |
| GET | `/plans/{planId}/weather` | `PlanQueryUseCase.weather` |
| GET | `/users/{username}/plans` | 일정은 본인만 (8.1 #1) |

### placeimport
| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| POST | `/place-imports` | `PlaceImportUseCase.request` |
| GET | `/place-imports/{jobId}` | `PlaceImportUseCase.getStatus` |
| DELETE | `/place-imports/{jobId}` | `PlaceImportUseCase.cancel` |

### conversation
| 메서드 | 경로 · 목적지 | 입력 포트 · 메서드 |
| --- | --- | --- |
| GET | `/conversations` | `ConversationQueryUseCase.myConversations` |
| GET | `/conversations/unread-count` | `ConversationQueryUseCase.unreadCount` (8.1 #11) |
| POST | `/conversations/direct` | `ConversationCommandUseCase.openDirect` (있으면 기존 반환) |
| POST | `/conversations/group` | `ConversationCommandUseCase.createGroup` (201) |
| GET | `/conversations/{conversationId}` | `ConversationQueryUseCase.getDetail` |
| PATCH | `/conversations/{conversationId}` | `ConversationCommandUseCase.update` (그룹 이름 · 내 알림 끄기) |
| POST | `/conversations/{conversationId}/members` | `ConversationCommandUseCase.invite` (그룹 초대) |
| PUT | `/conversations/{conversationId}/image` | `ConversationCommandUseCase.changeImage` (그룹 대표 사진 바꾸기, common 5.15) |
| DELETE | `/conversations/{conversationId}/image` | `ConversationCommandUseCase.changeImage(…, null)` (그룹 대표 사진 빼기) |
| GET | `/conversations/{conversationId}/image` | `ConversationQueryUseCase.groupImageUrl` → 302 서명된 저장소 주소 |
| GET | `/conversations/{conversationId}/messages` | `ConversationQueryUseCase.messages` (`cursor`: 이전 내역, `after`: 끊긴 동안 빠진 메시지 보충, 5.4.6, `attachment=IMAGE\|PLACE`: 공유한 이미지 · 장소만 → `ConversationQueryPort.findAttachmentMessagesBefore`, 장소는 `SHAREABLE` 조건으로 붙은 것만) |
| GET | `/conversations/{conversationId}/messages/{messageId}/image` | `ConversationQueryUseCase.imageUrl` → 302 서명된 저장소 주소 (common 5.10) |
| PATCH | `/conversations/{conversationId}/read` | `MessageUseCase.markRead` (HTTP 대체 수단) |
| DELETE | `/conversations/{conversationId}/members/me` | `ConversationCommandUseCase.leave` |
| STOMP SEND | `/app/dm.send` | `MessageUseCase.send` (메시지 보내기는 STOMP만. HTTP 보내기 API 없음) |
| STOMP SEND | `/app/dm.read` | `MessageUseCase.markRead` |
| STOMP SUBSCRIBE | `/user/queue/dm` (이벤트 종류는 `type`), `/user/queue/errors` | 출력: `MessagePushPort` · `@MessageExceptionHandler` |

STOMP 메시지 형식(보내기 · 이벤트 · 오류)은 [common_blueprint.md](common_blueprint.md) 5.9가 기준입니다.

#### 대화방 HTTP API 구현 현황 (2026-11-28, #188)

- **1:1만 구현했습니다.** 그룹(`/conversations/group`, 방장 · 초대 등)은 별도 이슈이고, STOMP 보내기 · 실시간 전달도 별도 이슈입니다. 마이그레이션은 V23(`conversations`, `conversation_members`, `messages`)이고 첨부 컬럼은 보내기 이슈에서 추가합니다. (V21은 `media_files`, V22는 #193이 씁니다)
- **볼 수 있는 메시지** = 지우지 않았고(`deleted_at IS NULL`) 내 참여 시각(`joined_at`) 이후에 보낸 메시지. `joined_at`과 메시지 `created_at`은 둘 다 앱 `Clock`이 정합니다(DB `now()`를 쓰지 않음). 다시 참여한 시각과 같은 시각의 메시지는 보입니다(`>=`). 서버가 여러 대가 되어 서버 간 시계 차이가 문제가 되면 '참여할 때의 마지막 메시지 id' 기준(`m.id > :visibleAfterId`)으로 바꿉니다. 내역 · 마지막 메시지 · 안 읽은 수가 모두 이 기준입니다. 안 읽은 메시지는 그중 상대가 보냈고 `last_read_message_id`보다 뒤에 있는 것입니다.
- `GET /conversations`: 배열. 참여 중이고 볼 수 있는 메시지가 있는 1:1 대화방만, 마지막 메시지 id 내림차순. `GET /conversations/{id}`는 메시지가 없어도 보이고, 그때 `updatedAt`은 내 참여 시각입니다.
- `POST /conversations/direct` `{username}`: 새로 만들면 201, 있으면 200(본문은 같은 `ConversationDto`). 상대가 없거나 ACTIVE가 아니면 404 `USER_NOT_FOUND`, 나 자신은 400 `SELF_CONVERSATION_NOT_ALLOWED`. 동시에 열어도 `INSERT … ON CONFLICT (direct_key) DO NOTHING`으로 하나만 생깁니다. **내가 나갔던 대화방이면 다시 참여**하고(참여 시각을 지금으로 바꿔 예전 메시지는 보이지 않음), 상대가 나간 상태는 그대로 둡니다(상대는 보내기 이슈에서 새 메시지를 받을 때 다시 참여).
- `GET /conversations/{id}/messages?cursor=|after=&size=`: `{ items, nextCursor }`, `items`는 항상 오래된 순. `size` 기본 30, 1~100. `cursor`와 `after`를 함께 보내면 400 `INVALID_INPUT`. 조회는 읽음 위치를 바꾸지 않습니다.
- `PATCH /conversations/{id}/read`: 본문 `{ lastReadMessageId }`는 선택이고 없으면 마지막 메시지까지. 뒤로 가지 않으며 동시 요청도 조건부 UPDATE로 막습니다. 이 대화방에서 볼 수 없는 메시지면 404 `MESSAGE_NOT_FOUND`. 204.
- `DELETE /conversations/{id}/members/me`: 204. 나간 뒤에는 목록에서 빠지고 상세 · 내역 · 읽음 · 나가기가 404 `CONVERSATION_NOT_FOUND`입니다. 참여하지 않은 대화방도 같은 404입니다(있다는 것을 알리지 않음).
- `GET /conversations/unread-count`: `{ count }`. 참여 중인 모든 대화방의 안 읽은 메시지 수 합.
- 응답 필드는 프론트 DTO에 맞췄습니다. `ConversationDto { id, partner { id, username, nickname, profileImageUrl }, lastMessage, unreadCount, updatedAt }`, `MessageDto { id, conversationId, senderId, isMine, text, attachment, createdAt }`. `partner.id` · `senderId`는 회원 공개 id(`users.public_id`), `nickname`은 이름이 없으면 아이디, `attachment`는 첨부를 만들 때까지 항상 null, 대화방 · 메시지 id는 문자열입니다.
- 남은 것: ~~차단 관계 확인~~(#256에서 함), 첨부, 그룹. 프론트는 아직 mock 계약(`POST /conversations`, 배열 내역, 조회 시 읽음)을 쓰므로 `BACKEND_PATHS`에 넣지 않았습니다. 프론트 연동 이슈에서 이 계약으로 바꿉니다.

#### 메시지 보내기 · 실시간 전달 구현 현황 (2026-11-28, #190)

- **STOMP:** `/api/v1/ws`(SockJS 없음)에서 `/app/dm.send` · `/app/dm.read`를 받고 `/user/queue/dm` · `/user/queue/errors`로 보냅니다. 형식은 common 5.9, 구조는 5.4입니다.
- **보내기 순서:** 본문 확인 → 대화방 행 `FOR UPDATE` → 참여 확인 → 같은 `clientMessageId`면 저장 없이 보낸 사람에게만 다시 확인(다른 대화방에서 쓴 값이면 400 `INVALID_INPUT`) → 1:1에서 나간 상대 다시 참여 → 저장 · `conversations.updated_at` · 보낸 사람 읽음 위치 → 커밋 후 전달.
- **읽음:** `PATCH /read`와 `/app/dm.read` 모두 읽음 위치가 실제로 앞으로 갔을 때만 참여 중인 회원(내 다른 탭 포함)에게 `READ_UPDATED`를 보냅니다.
- **Redis:** `REDIS_HOST`가 있을 때만 켜집니다(5.4.5). 로컬 compose에는 `--profile redis`로 띄우는 선택 서비스로 넣었습니다. 운영 `compose.prod.yml`은 `redis` 서비스를 함께 띄우고 백엔드에 `REDIS_HOST=redis`를 넣습니다.
- **남은 것:** 첨부(400 `ATTACHMENT_NOT_SUPPORTED`로 거절 중), ~~차단 확인~~(#256에서 함), 입력 중 표시 같은 추가 이벤트, 그룹 채팅, 프론트 연동.

#### 그룹 채팅 구현 현황 (2026-11-28, #201)

- **규칙(사용자 결정):** 방장 없음. 멤버 누구나 이름 변경 · 초대, **내보내기 없음**. 나를 포함해 3~10명(만들 때 나를 빼고 2명 이상), 이름 1~20자(코드 포인트, 앞뒤 공백 제거). 1:1과 같은 `/conversations` 자원(type `GROUP`)이고 메시지 내역 · 읽음 · STOMP 보내기도 그대로 씁니다.
- **마이그레이션 V24:** `conversation_members.muted`(값만 저장, 알림 기능 전), `messages.type`(TEXT · SYSTEM) · `system_payload`(JSONB), 그룹 이름 CHECK. V23의 본문 CHECK는 "TEXT는 본문 1~2,000자, SYSTEM은 본문 없이 payload"로 바뀌었습니다.
- **보이는 메시지:** 1:1은 참여 시각 이후, **그룹은 처음부터**입니다. 초대된 사람(나갔다가 다시 초대된 사람 포함)도 이전 대화를 전부 봅니다. 대신 들어올 때까지의 메시지는 읽은 것으로 두어 안 읽은 수가 쌓이지 않습니다.
- **안내 메시지(SYSTEM):** 만들기(`CREATED`) · 초대(`INVITED`) · 나가기(`LEFT`) · 이름 변경(`RENAMED`) · 사진 변경(`IMAGE_CHANGED`) · 사진 삭제(`IMAGE_REMOVED`). `system_payload`는 `{ event, actor{id, username}, targets[], title }`이고 사람은 그때의 아이디로 남깁니다. 안 읽은 수에 세지 않고, 마지막 메시지 미리보기에는 나옵니다. 보낸 사람(`sender_id`)은 그 일을 한 사람이고 `client_message_id`는 서버가 만듭니다.
- **초대:** 이미 참여 중인 사람은 건너뛰고(모두 참여 중이면 안내 메시지 없이 그대로), 초대 후 10명을 넘으면 409 `GROUP_FULL`. 1:1에는 400 `NOT_A_GROUP`. 없거나 ACTIVE가 아닌 아이디는 404 `USER_NOT_FOUND`.
- **이름 변경 · 알림 끄기:** `PATCH /conversations/{id}` `{ title?, muted? }`. 이름은 그룹만(1:1은 `NOT_A_GROUP`), 실제로 바뀔 때만 안내 메시지. 알림 끄기는 1:1 · 그룹 모두 내 설정만 바뀝니다.
- **대표 사진 (선택, V45 — V41은 #299, V42는 게시물 목록 인덱스, V48은 #310이 씀, common 5.15):** `conversations.image_media_id`(`media_files` FK `ON DELETE SET NULL`, CHECK로 그룹만). 만들기 요청의 `imageMediaId`(선택)와 `PUT · DELETE /conversations/{id}/image`(멤버 누구나)로 넣고 바꾸고 뺍니다. 사진은 media의 `ensureAttachableToGroupImage`(내가 올린 `GROUP_IMAGE`, 잠금은 이 트랜잭션 끝까지)로 확인합니다. 바꾸기 · 빼기는 대화방 행을 잠근 뒤 실제로 바뀔 때만 저장 · 안내 메시지를 남기고, 만들 때 넣은 사진은 `CREATED`만 남깁니다. 보기(`GET …/image`)는 참여 중인 사람에게만 `MediaDownloadUseCase.privateDownloadUrl`로 302입니다. 응답 `imageUrl`은 사진 id를 붙인 고정 주소(`?v=`)라 바뀌면 주소도 바뀝니다. 바꾸기 전 사진 파일은 지우지 않습니다(사진 정리 작업이 생기면 함께 정리).
- **나가기:** 그룹이면 남은 사람에게 `LEFT` 안내 메시지, 나간 사람(의 다른 탭)에게는 `CONVERSATION_UPDATED`. 마지막 사람이 나가도 대화방 행은 남습니다(아무에게도 보이지 않음).
- **동시성:** 초대 · 이름 변경 · 나가기 모두 메시지 보내기와 같은 대화방 행 `FOR UPDATE`를 거친 뒤 시각을 정합니다(5.4.4).
- **응답:** `ConversationDto`에 `type` · `title` · `members`(그룹, 나 포함, `isMe`) · `memberCount` · `muted` · `createdAt`이 추가되고 `partner`는 1:1에만 있습니다. `MessageDto`에 `type` · `sender{id, username, nickname, profileImageUrl}` · `system`이 추가됐습니다. 목록은 1:1과 그룹이 마지막 메시지 최근 순으로 섞여 나옵니다.

#### 읽음 표시 (2026-11-29, #217)

- 대화방 응답(목록 · 상세 · 만들기 · 바꾸기)에 **읽음 위치** `readPositions: [{ userId(공개 id), lastReadMessageId | null }]`를 넣습니다. 그룹은 참여 중인 사람만 넣고 나간 사람은 빠집니다. 1:1은 나간 상대도 `partner`로 계속 보이므로 넣습니다(읽지 않고 나갔다면 내 메시지의 "1"이 그대로 남음).
- 프론트가 메시지마다 "아직 안 읽은 사람 수" = 보낸 사람을 뺀 참여자 중 `lastReadMessageId < 메시지 id`인 사람 수를 계산해 카카오톡처럼 보여 줍니다(0이면 숨김, 1:1 · 그룹 같음). 보낸 사람은 보낼 때 읽음 위치가 그 메시지로 옮겨지고, 그룹에 새로 들어온 사람은 들어올 때까지의 메시지를 읽은 것으로 저장되므로 따로 처리하지 않습니다.
- 실시간: 읽으면 이미 있는 `READ_UPDATED`, 새 메시지는 보낸 사람의 위치가 그 메시지로 옮겨진 것으로 프론트가 캐시를 바로 고칩니다. 누가 읽었는지 목록은 범위 밖입니다.

#### 사진 첨부 (2026-11-29, #230)

- **규칙(사용자 결정):** 메시지 하나에 사진 1장, 글은 선택(사진 + 글을 한 메시지로). 사진은 비공개 버킷에 두고 참여자만 서명된 주소로 봅니다(common 5.10). 장소 첨부는 아래 #236, 게시물 첨부는 아직 400 `ATTACHMENT_NOT_SUPPORTED`.
- **마이그레이션 V28** (V26 · V27은 #229가 씀): `media_files.purpose`(`FEED` 기본 · `MESSAGE`), `messages.attachment_type`(`IMAGE`) · `attachment_media_id`(`media_files` FK `RESTRICT`, UNIQUE: 사진 한 장은 메시지 하나에만). 본문 CHECK는 "TEXT는 본문 1~2,000자 **또는** 첨부(본문은 없거나 1~2,000자)"로 바뀝니다. 장소 첨부는 `attachment_type`에 `PLACE`와 장소 컬럼을 더해 같은 자리에 붙입니다.
- **보내기 순서:** 본문 · 첨부 형식 확인(domain) → 대화방 행 `FOR UPDATE` → 참여 확인 → 같은 `clientMessageId`면 기존 메시지로 다시 확인(사진 확인 안 함) → **사진 확인**: media `ensureAttachableToMessage`(사진 행 잠금, 소유자 · 상태 · 용도) → 다른 메시지에 쓴 사진이면 409 `MESSAGE_IMAGE_IN_USE`(UNIQUE 위반도 같은 오류) → 저장 → 커밋 후 전달.
- **응답:** `MessageDto.attachment`는 `{ type: "IMAGE", url: "/api/v1/conversations/{id}/messages/{messageId}/image" }`. 저장소 주소를 넣지 않으므로 내역 · 이벤트 · 마지막 메시지가 만료되지 않습니다. 앞부분 `/api/v1`은 서블릿 경로입니다.
- **사진 열기:** `GET …/messages/{messageId}/image`는 참여 확인 → 그 메시지가 내 기준으로 보이는지(내역과 같은 `visibleFrom`, 지우지 않음) → 사진 첨부가 있는지 → media `MediaDownloadUseCase.privateDownloadUrl` → 302 + `Cache-Control: private, max-age=540`. 실패는 모두 404(`CONVERSATION_NOT_FOUND` · `MESSAGE_NOT_FOUND`).
- **남은 것:** 사진 정리(메시지 삭제 · 대화방이 비었을 때 저장소 파일, #171과 함께), 서버 측 이미지 확인(디코딩 · EXIF).
- **동시 보내기 (#239):** 같은 사진으로 보내기 두 개가 동시에 들어와도(다른 대화방 두 곳 · 같은 대화방에 다른 `clientMessageId`) 하나만 저장되고 다른 쪽은 409 `MESSAGE_IMAGE_IN_USE`인지 `SendImageConcurrencyTest`가 실제 트랜잭션 두 개로 확인합니다. 다른 대화방이면 대화방 잠금이 겹치지 않으므로 사진 행 잠금(또는 UNIQUE)이 막습니다.

#### 장소 첨부 (2026-11-30, #236)

- **규칙(사용자 결정):** 메시지에는 장소 id만 저장하고(장소 참조), 카드는 볼 때마다 지금 장소 정보로 보여 줍니다(common 5.12). 메시지 하나에 장소 1개, 글은 선택. 사진과 장소를 함께 보내지 않습니다(첨부 1개).
- **마이그레이션 V34** (V29~V31 · V33은 #216 · #235 · #237이 씀): `messages.attachment_place_id`(`places` FK **`ON DELETE SET NULL`**, 부분 인덱스 `ix_messages_attachment_place`). `ck_messages_attachment`는 "사진은 사진 id만, 장소는 장소 id만(지워지면 null 허용)"으로 바뀝니다. 본문 CHECK는 그대로입니다.
- **보내기 순서:** 사진과 같고, 첨부 확인에서 장소 공개 id → 내부 id(`ConversationQueryPort.findShareablePlaceId`, 조회 어댑터가 `places`를 읽기만 함). 지워지지 않은 공개 장소만, 아니면 404 `PLACE_NOT_FOUND`(대화 모듈 오류 코드). 장소는 잠그지 않습니다(보낸 뒤 지워져도 카드가 null이 될 뿐). 확인과 저장 사이에 장소 행이 실제로 지워지면 FK 위반을 `MessagePersistenceAdapter`가 404 `PLACE_NOT_FOUND`로 바꿉니다(지금 장소 삭제는 soft delete라 드묾).
- **응답:** 메시지 SQL이 `places`를 LEFT JOIN해 `SharedPlace`를 싣고, `MessageAttachmentResponse`가 `{ type: "PLACE", place: PlaceDto | null }`로 바꿉니다. 메시지 목록 API와 실시간 `MESSAGE_CREATED`가 같은 형식을 씁니다(out-adapter `DmEventPayload`가 in-adapter의 이 클래스를 일부러 공유함. 클래스 주석에 기록). JOIN 조건은 `deleted_at IS NULL AND visibility = 'PUBLIC'`이고, 보는 사람에 따라 다르게 하지 않습니다(대화방 모두에게 같은 카드).
- 장소 검색(`GET /places/search`)은 #430에서 HTTP가 생겨, 검색으로 고른 `places`의 장소를 보낼 수 있습니다(프론트는 `MEMBER_MAP_BACKEND=1`일 때 백엔드 검색).

#### 게시물 공유 첨부 (2026-11-30, #241)

- **규칙(사용자 결정):** 메시지에는 게시물 id만 저장하고, 카드는 볼 때마다 **보는 사람의 권한으로** 보여 줍니다(common 5.13). 볼 수 없으면 게시물은 빼고 작성자만 보여 줘서 프로필로 가 팔로우할 수 있게 합니다. 작성자와 차단 사이면 작성자도 뺍니다. 메시지 하나에 게시물 1개, 글은 선택.
- **마이그레이션 V36** (V34는 #238 장소 첨부, V35는 #254 장소 카테고리): `messages.attachment_feed_id`(`feeds` FK **`ON DELETE SET NULL`**, 부분 인덱스 `ix_messages_attachment_feed`). `ck_messages_attachment`는 "종류마다 그 종류의 id만"으로 바뀝니다.
- **보내기:** `postId`는 게시물 공개 id(UUID, #200)이고 `FeedAccessQueryUseCase.idOf`로 내부 id로 바꾼 뒤(없으면 `POST_NOT_FOUND`) 첨부 확인에서 `isReadableBy(내부 id, 보내는 사람)`. 카드의 `id`도 공개 id(`SharedPost.publicId`)입니다. 볼 수 없으면 404 `POST_NOT_FOUND`(대화 모듈 오류 코드). 작성자가 지우면 실제 삭제라, 확인과 저장 사이에 지워지면 FK 위반을 `MessagePersistenceAdapter`가 404 `POST_NOT_FOUND`로 바꿉니다. 메시지 행(`messages`)에는 게시물 내부 id를 저장하고, 밖으로는 공개 id만 오갑니다(#200).
- **카드(내역 · 마지막 메시지):** 조회 어댑터가 `feeds` · `users`(작성자)를 LEFT JOIN하고, 첫 사진(`feed_photos` · `media_files`, 확인이 끝난 사진이 있는지만)과 첫 줄(`excerpt`, 본문의 첫 줄 100자까지)은 보는 사람이 볼 수 있을 때만 읽습니다. 카드의 `imageUrl`은 게시물 대표 사진 주소(`/api/v1/feeds/{publicId}/cover`, 302 → 서명 주소)라 메시지가 오래 남아도 만료되지 않습니다. 볼 수 있는지는 SQL `POST_READABLE`이 `Feed.ensureReadable` · `Visibility.allows`와 같은 조건으로 판단합니다(`follows` · `user_blocks`를 읽기만 함). 차단 사이(`POST_BLOCKED`, 양방향)면 볼 수 없고 작성자도 빼며, 작성자 본인은 차단과 관계없이 봅니다. 두 판단은 `LEFT JOIN LATERAL`(`postAccess`)로 한 행에 한 번만 계산합니다. 내역에서 메시지마다 in-port를 부르면 N+1이라 SQL로 맞췄으므로, **게시물 공개 규칙이 바뀌면 이 SQL도 함께 고칩니다.**
- **실시간:** `MESSAGE_CREATED`는 받는 사람마다 볼 수 있는지가 달라서, 보낸 뒤 `findPostViewers(게시물, 받는 사람들)`로 볼 수 있는 사람과 작성자와 차단 사이인 사람을 정하고(`PostViewers`, `SentMessage.postViewers`), 전달 어댑터가 받을 카드(전체 · 작성자만 · 둘 다 없음)마다 나눠 publish합니다. 같은 `clientMessageId`로 다시 보내면 보낸 사람 기준으로 다시 정합니다.

#### 차단 확인 (2026-12-01, #256)

- **규칙(사용자 결정):** 이미 있는 1:1은 목록 · 내역을 그대로 두고, 차단한 쪽은 보내지 못하며 차단당한 쪽이 보낸 메시지는 차단한 쪽에게 숨깁니다. 그룹은 보내기를 막지 않되 **차단 사이인 두 사람이 서로 보낸 글을 숨깁니다.** 1:1 · 그룹 모두 **차단을 풀어도 차단 중에 보낸 글은 계속 숨깁니다.** 그룹 만들기 · 초대에서 초대하는 사람과 초대받는 사람 사이만 봅니다. 나를 차단한 회원의 프로필은 404입니다. 알리는 방식은 팔로우와 같습니다(내가 차단: 409 해제 안내, 상대가 차단: 드러내지 않음). 표는 common 5.14.
- **판단:** `application/service/ChatBlocks`가 social `RelationQueryUseCase.hasBlocked`를 두 방향으로 부릅니다. 새 1:1 열기 · 초대는 내가 차단 409 `CANNOT_CHAT_BLOCKED` · 상대가 차단 404 `USER_NOT_FOUND`(user 모듈과 같은 코드 · 문구를 `ConversationErrorCode`에 둠. 다른 모듈의 domain 오류 코드는 쓰지 않음, 6.1), 이미 있는 1:1에서 보내기는 내가 차단했으면 409 `CANNOT_CHAT_BLOCKED`이고, 상대가 나를 차단했으면 막지 않고 상대에게 숨깁니다(아래).
- **숨긴 메시지 (V40 `message_hidden_users(message_id, user_id)`):** 보낼 때 `MessageService`가 대화방 참여자(나간 사람 포함) 중 보낸 사람과 차단 사이(`RelationQueryUseCase.blockedUserIds`, 양방향)인 사람을 골라 이 테이블에 남깁니다. 1:1(나를 차단한 상대에게 보낸 메시지)과 그룹이 같은 방식입니다.
  - 숨긴 사람에게는 실시간으로 전달하지 않고, 1:1에서 나갔어도 다시 참여시키지 않습니다. 보낸 사람에게는 평소처럼 확인(`MESSAGE_CREATED`)이 가고 "안 읽음"이 그대로 남습니다.
  - 조회 어댑터의 `NOT_HIDDEN_FOR`(내역 · 끊김 보충 · 마지막 메시지 · 안 읽은 수 · 전체 안 읽은 수 · 사진 열기)와 `MessageJpaRepository.NOT_HIDDEN`(읽음: 마지막 메시지 · 읽을 메시지 확인, native SQL)이 보는 사람에게 숨긴 메시지를 뺍니다. 그래서 숨긴 메시지는 읽음 처리도 되지 않습니다.
  - 차단 시각으로 판단하지 않고 메시지에 남기므로 **차단을 풀어도 계속 보이지 않습니다.** 차단 전 메시지 · 차단을 푼 뒤의 메시지 · 안내 메시지(SYSTEM)는 숨기지 않습니다.
  - 숨긴 상대가 나중에 그룹에 다시 초대돼도(그룹은 처음부터 보임) 그 메시지는 보이지 않습니다. 보낼 때 참여자가 아니었던 사람은 남기지 않습니다.
  - V39는 #270이 씁니다.
- **1:1 열기:** 차단 사이면 `saveDirectIfAbsent`를 부르지 않고 `ConversationPersistencePort.findDirectId(directKey)`로 이미 있는 대화방만 엽니다(내가 나갔으면 다시 참여). 없으면 위 오류입니다. 나 자신 확인(400)이 먼저입니다.
- **보내기:** 같은 `clientMessageId` 확인 뒤, 첨부 확인 전에 1:1이면 확인합니다(`Conversation.directPartnerOf`). 그래서 차단 전에 저장된 메시지를 다시 보내 주는 것은 막지 않고, 막힌 보내기는 나간 상대를 다시 참여시키지 않습니다.
- **초대:** `planInvite`로 새로 오거나 다시 오는 사람만 확인합니다(이미 참여 중인 사람은 건너뛰므로 보지 않음). 들어오는 사람의 읽음 위치는 초대하는 사람 기준이 아니라 대화방의 마지막 메시지(`MessagePersistencePort.findLatestId`, 숨김과 관계없음)입니다. 초대하는 사람에게 숨긴 메시지도 들어오는 사람에게는 보이므로, 내 기준으로 두면 그 메시지가 안 읽은 메시지로 남습니다.
- **프로필:** #278(user `GET /users/{username}` 행)을 따릅니다. 상대만 나를 차단했으면 404 `USER_NOT_FOUND`, 내가 차단했으면(서로 차단 포함) 200에 `isBlocked: true`입니다. 채팅은 이 응답을 쓰지 않고 위 `ChatBlocks`로 따로 판단합니다.
- **응답 `blockedByMe`:** 참여자 조회(`SELECT_MEMBERS`)가 `user_blocks`에서 "보는 사람 → 참여자" 방향만 읽어(`blocked_by_viewer`) 1:1 상대의 값을 `ConversationSummaryResult.blockedByMe`로 싣습니다. 목록 · 상세 · 열기 · 만들기 · 바꾸기 응답 모두 같습니다. 반대 방향은 싣지 않습니다.
- **동시성:** 차단과 보내기가 동시에 오면 차단 커밋 직전에 확인을 지난 메시지 하나는 저장될 수 있습니다(대화방 잠금과 차단의 쌍 잠금이 다름). 차단 직전에 보낸 메시지와 같은 결과라 막지 않습니다.
- **테스트:** 서비스(`ConversationCommandServiceTest` · `MessageServiceTest`), HTTP(`ConversationIntegrationTest.hiddenMessages` · `GroupConversationIntegrationTest.blocked` · `hiddenMessages`), STOMP(`DmStompIntegrationTest.sendBlocked` · `groupBlocked`), 프로필(`UserProfileIntegrationTest.blocked`).

### notification
| 메서드 | 경로 | 입력 포트 · 메서드 |
| --- | --- | --- |
| GET | `/notifications` | `NotificationUseCase.list` (커서, size 1~50) |
| GET | `/notifications/unread-count` | `NotificationUseCase.unreadCount` |
| PATCH | `/notifications/{notificationId}/read` | `NotificationUseCase.markRead` (204, 남의 알림 404) |
| POST | `/notifications/read-all` | `NotificationUseCase.markAllRead` (204) |
| GET | `/me/devices` | `DeviceUseCase.list` (마지막 사용 최근 순) |
| POST | `/me/devices` | `DeviceUseCase.register` (토큰 기준 한 행, 200) |
| PATCH | `/me/devices/{deviceId}` | `DeviceUseCase.updatePushEnabled` (남의 기기 404) |
| DELETE | `/me/devices/{deviceId}` | `DeviceUseCase.remove` (204, 남의 기기 404) |

> **앱 안 알림 구현 (#319, API 계약은 common 5.16):**
> - **저장:** `notifications`(V47). 받는 사람 · 종류 · 한 사람 · 대상(`target_type` FEED | COMMENT | PLAN, `target_id`, FK 없음) · 읽음만 두고 **문구 · 링크는 저장하지 않습니다**(8.2 #12). 조회할 때 대상을 읽어 `postId` · `commentId` · `commentText`를 싣고 문구는 프론트가 만듭니다. 팔로우 · 좋아요 · 일정 알림은 부분 UNIQUE(`ux_notifications_once`, 팔로우는 대상이, 일정 알림은 한 사람이 NULL이라 `NULLS NOT DISTINCT`) + `INSERT … ON CONFLICT DO NOTHING` 한 문장이라, 취소 후 다시 하거나 동시에 와도 하나만 남습니다. 한 사람(`actor_id`)은 일정 알림만 NULL입니다(`ck_notifications_actor`).
> - **만들기:** feed · social이 저장 직후 이벤트를 발행하고(6.4), notification의 `SocialNotificationListener` · `FeedNotificationListener`가 커밋 후(`AFTER_COMMIT`) 받아 `AfterCommitNotifier`로 **새 트랜잭션(REQUIRES_NEW)**에서 저장합니다. 실패하면 로그만 남겨 원래 요청(팔로우 · 좋아요 · 댓글)은 성공으로 끝납니다. 누구에게 무엇을 알릴지(답글이면 원래 댓글 작성자에게 `COMMENT_REPLY` + 게시물 작성자에게 `COMMENT`, 같은 사람이면 하나만)는 리스너가, 나에게 한 일 거르기는 `NotificationService.notify`가 합니다. 서버가 커밋 직후 중단되면 그 알림은 빠질 수 있습니다(알림은 유실을 허용, 6.4).
> - **보이는 알림:** 목록 · 안 읽은 수가 같은 SQL 조건(`NotificationQueryAdapter.FROM_VISIBLE`)을 씁니다. 한 사람이 있으면 ACTIVE, 받는 사람과 차단 사이가 아님, 대상 댓글 · 게시물이 지워지거나 숨겨지지 않음, 받는 사람이 게시물을 볼 수 있음(게시물 공개 규칙과 같은 SQL이라 **규칙이 바뀌면 함께 고칩니다**), 대상 일정이 지워지지 않음. 저장할 때가 아니라 볼 때 판단해서, 차단을 풀거나 팔로우하면 다시 보입니다.
> - **실시간:** 저장한 트랜잭션이 커밋되면 `StompNotificationPushAdapter`가 `UserPushRelay`로 `/user/queue/notifications`에 `NOTIFICATION_CREATED`만 보냅니다. 보일지는 조회 때 정해져서 내용은 싣지 않습니다.
> - **수신 설정:** `user_settings`(#100)는 푸시용 값이라 앱 안 알림 저장에는 쓰지 않습니다. 푸시 발송(아래)이 `UserSettingsUseCase`로 읽습니다.
> - **탈퇴:** `NotificationWithdrawalListener`가 `UserWithdrawnEvent`(동기 · 같은 트랜잭션)를 받아 그 회원이 받은 알림 · 한 일의 알림을 지웁니다.
> - **일정 알림 (#479):** 이벤트가 아니라 시각으로 생기는 알림이라 notification의 `PlanReminderScheduler`(`adapter/in/scheduler`, 매시 정각, `pickong.notification.plan-reminder.cron`)가 `PlanReminderUseCase.sendDue`를 부릅니다. `PlanReminderQueryAdapter`가 plans · plan_items · places · user_settings · users를 읽기만 해(6.1 조회 예외) 알릴 시각(방문할 날 − 전날이면 1일 + 정각, 한국 시간)이 `(지금 − catch-up 3시간, 지금]`에 든 일정을 찾습니다: 주인 ACTIVE, `DONE` 아님, 보이는 장소(일정 화면 `PlanQueryAdapter.SELECT_ITEMS`와 같은 SQL이라 **규칙이 바뀌면 함께 고칩니다**) 있음, 알릴 시각 전에 만들었거나 날짜를 옮김(`COALESCE(date_changed_at, created_at)`, #495), 아직 알리지 않음(날짜를 옮기면 plan의 `PlanDateChangedEvent`로 그 일정의 알림을 지워 다시 알림). `PlanReminderService`는 트랜잭션 없이 일정마다 `NotificationUseCase.notify`(자기 트랜잭션)를 불러, 한 건이 실패해도 나머지는 저장되고 각 알림은 커밋 뒤 다른 알림과 같은 길로 실시간 소식 · 푸시가 갑니다. catch-up 덕분에 배포 · 재시작으로 정각 실행을 놓쳐도 다음 실행이 보내고, 중복은 `ux_notifications_once`가 막습니다(서버 여러 대여도 하나). 오늘 · 내일 일정만 보도록 `ix_plans_date_not_done`(DONE이 아닌 일정의 `plan_date`)을 둡니다.
> - **후속:** 메시지는 알림 목록에 넣지 않습니다(대화 목록의 안 읽음). 구매 · 크리에이터 알림, 오래된 알림 정리는 남았습니다.
> - **테스트:** `NotificationServiceTest`, HTTP(`NotificationIntegrationTest`: 모양 · 커서 · 보이는 조건 · 읽음 · 중복 · 일정 알림), 이벤트 흐름(`NotificationEventIntegrationTest`: 실제 커밋 후 생성 · 탈퇴 정리), 일정 알림(`PlanReminderServiceTest`, `PlanReminderQueryIntegrationTest`: 기본 시각 · 고른 시각 · 상태 · 보이는 장소 · 만든 시각 · 회원 상태 · 한 번만).

> **푸시 구현 (#383, API 계약은 common 5.21):**
> - **발송:** FCM HTTP v1(`firebase-admin`, Firestore · Cloud Storage 클라이언트는 빼서 의존성을 줄임). `PushSenderPort`의 구현은 `adapter/out/external/fcm/`의 `FcmPushSender`이고, `FcmConfig`가 `pickong.push.fcm.credentials`(`FIREBASE_CREDENTIALS`, 서비스 계정 키 JSON 원문 또는 base64)가 있으면 FCM, 없으면 로그만 남기는 `LoggingPushSender`를 고릅니다(로컬 · 테스트). 값이 있는데 읽을 수 없으면 앱이 시작하지 않습니다. 모든 플랫폼에 같은 `notification { title, body }` + `data { type, link }`를 보내고, 웹만 같은 대화방 겹치기(tag)와 누르면 열 주소(`fcm_options.link`, https일 때만)를 더합니다. 앱이 생기면 apns · android 설정만 더합니다.
> - **기기:** `user_devices`(V58, 토큰 UNIQUE, 플랫폼 CHECK). 등록은 `INSERT … ON CONFLICT (device_token) DO UPDATE` 한 문장이라 같은 토큰이 동시에 와도 한 행이고, 다른 회원의 토큰이면 그 행을 옮깁니다(SET 안의 `user_devices.*`는 바꾸기 전 값이라 원래 주인과 비교). 등록 뒤 10대를 넘으면 마지막 사용이 오래된 기기를 지웁니다. 예전 user 모듈의 쓰지 않던 `UserDeviceJpaEntity`(보류 때의 자리표시)는 지웠습니다.
> - **흐름:** ① 앱 안 알림: `NotificationService.notify`가 새로 저장했을 때만(`insertOnce … RETURNING id`) `NotificationCreatedEvent`를 발행합니다. ② 메시지: conversation의 `MessageService.send`가 `MessageSentEvent`를 발행합니다(받을 사람 = 새 메시지를 받는 회원 − 보낸 사람 − 차단으로 숨긴 사람 − 대화방 알림을 끈 사람, `Conversation.pushRecipientsOfNewMessage`. 없으면 발행하지 않고, 같은 clientMessageId 다시 보내기 · 안내 메시지는 발행하지 않음). 두 이벤트 모두 `PushListener`가 커밋 후(`AFTER_COMMIT`) 받아 **자기 실행 스레드(2개, 대기열 1000)**에 넘기고, 스레드가 `PushUseCase`를 부릅니다(`ImportJobRequestedListener`와 같은 방식). 대기열이 가득 차면 그 푸시는 버립니다.
> - **보낼지 정하기 (`PushService`):** 트랜잭션 없이 ① 받는 사람의 보낼 기기(`PushTargetQueryAdapter`: 기기별 푸시 켬 + 회원 ACTIVE, users를 읽기만 함)를 먼저 찾아 없으면 끝내고 ② 알림 설정(`pushEnabled` + 종류) ③ 앱 안 알림은 목록과 같은 조건(`FROM_VISIBLE`)으로 그 한 줄을 다시 읽어 보이지 않으면 보내지 않습니다. 메시지는 회원마다 설정을 한 번만 읽습니다. 문구는 `PushTexts`(프론트 `notificationText.ts`와 같은 문구, 바뀌면 함께 고침).
> - **실패:** FCM 호출 동안 DB 연결을 잡지 않으려고 읽기 · 보내기 · 지우기를 따로 합니다. `UNREGISTERED` · `SENDER_ID_MISMATCH`인 기기는 지우고(`deleteByIds`, 이 메서드만 저장소에서 트랜잭션을 엶), `INVALID_ARGUMENT` 등은 메시지 문제일 수 있어 로그만 남깁니다. 다시 보내지 않으며 예외를 밖으로 던지지 않습니다(푸시는 유실 허용, 6.4).
> - **탈퇴:** `NotificationWithdrawalListener`가 익명화 때 그 회원의 기기도 지웁니다. 탈퇴 유예 · 정지 중에는 ACTIVE가 아니라 보내지 않습니다.
> - **오래 쓰지 않은 기기:** `StaleDeviceCleanupScheduler`(`adapter/in/scheduler`, 매일 04:20)가 `DeviceUseCase.deleteStale`로 마지막 사용이 `pickong.push.device.stale-after`(15일)보다 오래된 기기를 회원과 상관없이 지웁니다. 로그인이 저절로 풀린 브라우저는 로그아웃 때의 해제를 거치지 않아서입니다. 로그인 유지 기간(`refresh-token.ttl` 7일)보다 길게 두어, 앱을 열 때마다 다시 등록하는 아직 로그인된 기기는 지우지 않습니다.
> - **테스트:** 문구(`PushTextsTest`), 보내는 조건(`PushServiceTest`), FCM 응답별 기기 지우기(`FcmPushSenderTest`), HTTP(`DeviceIntegrationTest`: 등록 · 다시 등록 · 옮기기 · 10대 · 오래 쓰지 않은 기기 정리 · 이름 · 오류 · 404 · 401), 실제 커밋 후 발송(`PushEventIntegrationTest`: 팔로우 · 설정 · 비정상 회원 · 1:1 메시지 · 대화방 알림 끔), 이벤트 발행(`MessageServiceTest`).

### moderation · creator · settlement · payment (관리자 API 포함)
| 메서드 | 경로 | 모듈 | 입력 포트 · 메서드 |
| --- | --- | --- | --- |
| POST | `/reports` | moderation | `ReportUseCase.report` (로그인 회원 접수. 게시물·댓글, 201) |
| GET | `/admin/reports` | moderation | `ReportAdminUseCase.list` |
| POST | `/admin/reports/{reportId}/resolve` | moderation | `ReportAdminUseCase.resolve` |
| GET | `/admin/users` | moderation | `UserAdminQueryUseCase.list` (`q`, `filter`, 배열 응답) |
| GET | `/admin/users/{userId}/overview` | moderation | `UserAdminQueryUseCase.overview` (회원 목록과 같은 관리자 권한, 활동별 최신 20건) |
| POST | `/admin/users/{userId}/sanctions` | moderation | `SanctionUseCase.sanction` → `UserStatusUseCase`, 201 |
| DELETE | `/admin/users/{userId}/sanctions/{sanctionId}` | moderation | `SanctionUseCase.revoke`, 204 |
| POST | `/visits` | analytics | `VisitUseCase.record` (비로그인 허용, CSRF 필요, 204. `visitorId` 필수, `source`는 선택·최대 200자. 검증 실패 · 본문 형식 오류는 400 `INVALID_INPUT`) |
| GET | `/admin/stats` | analytics | `ServiceStatsQueryUseCase.getStats` |
| GET | `/admin/audit-logs` | admin | `AdminAuditLogQueryUseCase.list` (최고 관리자만, 선택 `action` · `adminUsername` · `from` · `to`, `page`, 50개씩. 날짜 · 쪽 번호 형식 오류는 400 `INVALID_INPUT`) |
| POST | `/admin/audit-logs/export` | admin | `AdminAuditLogQueryUseCase.recordCsvExport` (SUPER_ADMIN, CSRF, 204) |
| GET | `/admin/comments` | feed | `AdminCommentQueryUseCase.list` (`q`, `filter`=ALL, REPORTED, HIDDEN, `page`) |
| PATCH | `/admin/comments/{commentId}` | feed | `FeedModerationUseCase.setCommentHidden` (204, 숨길 때 사유 필수) |
| GET | `/admin/stats/withdrawals` | analytics | `AdminInsightQueryUseCase.withdrawals` |
| GET | `/admin/stats/contents` | analytics | `AdminInsightQueryUseCase.contentPerformance` (`days` 0·7·30·90, `limit` 10·100, `applied`. 빠지면 0 · 10. 허용값 밖이거나 정수 형식이 아니면 400 `INVALID_INPUT`) |
| GET | `/admin/stats/usage` | analytics | `UsageTrendQueryUseCase.getTrend` (`days`=7, 30, 90) |
| GET | `/admin/stats/regions`, `/admin/stats/region-shapes` | analytics | 지역별 게시물과 저장 수, 시군구 경계(GeoJSON) |
| GET | `/admin/stats/activity` | analytics | 최근 가입, 게시물, 댓글, 신고 12건 |
| GET | `/admin/stats/heatmap` | analytics | 요일과 시간대별 활동 (`days`=7, 30, 90) |
| GET | `/admin/stats/inflow` | analytics | `TrafficQueryUseCase.inflow` (`days`=7, 30, 90. 기본 30) |
| GET | `/admin/stats/retention` | analytics | `TrafficQueryUseCase.retention` (기준은 어제) |
| GET, PATCH | `/admin/collections`, `/admin/collections/{collectionId}` | collection | `AdminCollectionUseCase` (목록, 상세, 숨김과 판매 관리) |
| GET | `/admin/stats/returning-engagement` | analytics | `ReturningEngagementUseCase.report` (GA4, 어제까지 30일, 서버당 15분 캐시. 조회 실패는 1분 뒤 재시도) |
| GET | `/admin/system-status` | monitoring | `SystemStatusUseCase.getStatus` (DB, Redis, 사진 저장소, 메모리, 디스크, 배포 정보, 최근 24시간 요청, 정기 작업, 최근 7일 Refresh Token 재사용 `RefreshReuseStatsUseCase.lastWeek`) |
| GET | `/admin/api-usage` | monitoring | `ApiUsageUseCase.list` (활성 관리자, 이번 달 및 최근 7일) |
| PUT | `/admin/api-usage/{id}/limit` | monitoring | `ApiUsageUseCase.updateLimit` (SUPER_ADMIN, CSRF, 감사 기록) |
| GET | `/admin/feeds` | feed | `FeedAdminQueryUseCase.list` (`q`, 배열 응답) |
| GET | `/admin/feeds/{feedId}` | feed | `FeedAdminQueryUseCase.detail` (#578). 공개 범위 · 숨김 검사 없이 `FeedViewUseCase.viewOf(feed, 작성자 id)`로 조립하고 본인 전용 값은 응답에서 뺌 |
| PATCH | `/admin/feeds/{feedId}` | feed | `FeedModerationUseCase.setHidden`, UUID, 200 |
| POST | `/creators/apply` | creator | `CreatorUseCase.apply` (현재 구현, 201. 본문에 userId 없음) |
| GET | `/me/creator` | creator | `CreatorUseCase.myStatus` (마스킹 `account` 또는 null, 등급 `feeRate` 또는 null) |
| GET | `/admin/creators/apply` | creator | `CreatorReviewUseCase.applications` (현재 구현. `status=PENDING\|REVIEWED`) |
| GET | `/admin/creators/apply/count` | creator | `CreatorReviewUseCase.pendingCount` (현재 구현) |
| PATCH | `/admin/creators/apply/{applicationId}` | creator | `CreatorReviewUseCase.reviewWithApplicant` (현재 구현. 신청 공개 UUID) |
| GET · PUT | `/me/creator/payout-account` | creator | 계좌 조회·등록·변경. 평문 계좌번호는 반환하지 않음 |
| PATCH | `/admin/creator/deprive/{userId}` | creator | 미구현. 자격 정지 API 없음 |
| GET | `/me/creator/settlements`, `/{settlementId}` | settlement | 미구현. 정산 조회는 계획 |
| POST | `/admin/settlements/close` | `SettlementCloseUseCase.close` | 판매자·월 집계 및 구매 연결 (5.2.6) |
| POST | `/payments/prepare` | payment | `PaymentUseCase.prepare` |
| POST | `/payments/confirm` | payment | `PaymentUseCase.confirm` |
| GET | `/me/payments` | payment | `PaymentQueryUseCase.myPayments` |
| POST | `/payments/toss/webhook` | payment | `PaymentRecoveryUseCase.acceptWebhook` |
| GET · POST | `/admin/creator-grades` | creator | 등급 조회 · 생성 |
| PATCH | `/admin/creator-grades/{gradeId}` | creator | 등급 수수료율 수정 |
| GET · PUT | `/admin/creators/{userId}/grade` | creator | 등급 조회 · 배정 |
| GET | `/admin/sales/report` | settlement | `AdminSalesUseCase.report` (최고 관리자. `from`, `to` 포함, 최대 366일) |
| GET | `/admin/sales/ledger` | settlement | `AdminSalesUseCase.ledger` (`type`은 빈 값, SALE, REFUND. `page` 0부터 20개) |
| GET | `/admin/sales/ledger.csv` | settlement | `AdminSalesUseCase.ledgerCsv` (다운로드마다 감사 기록) |
| GET | `/admin/sales/collections` | settlement | `AdminSalesUseCase.collections` (기간 합계는 `totals`) |
| GET | `/admin/sales/sellers` | settlement | `AdminSalesUseCase.sellers` |
| GET | `/admin/sales/monthly` | settlement | `AdminSalesUseCase.statement` (`year`) |
| GET | `/admin/sales/monthly.csv` | settlement | `AdminSalesUseCase.statementCsv` (다운로드마다 감사 기록) |

관리자 로그인과 세션 발급은 [공통 API 계약](common_blueprint.md#511-관리자-지도-장소와-사진)을 따릅니다. 현재 관리자 API는 `auth/adapter/in/security/SecurityConfig`의 공통 체인에서 `ROLE_ADMIN`을 검사합니다. `common/security/AdminAccountStatusFilter`는 `AdminAccessVerifier` SPI를 통해 `admin/application/service/AdminAccountAccessService`가 확인한 ACTIVE 관리자만 허용합니다. 회원 JWT는 `ROLE_USER`만 부여하며 관리자 계정으로 전환하지 않습니다. 실제 관리자 ID는 `@CurrentAdmin AdminPrincipal`에서 읽습니다. 세션의 쿠키 범위와 로그인 시도 제한은 백엔드 실행 가이드를 참고합니다.

#### 크리에이터 신청·심사 구현 현황

공통 정책은 [common_blueprint.md 5.17](common_blueprint.md#517-크리에이터-신청과-심사-현재-구현)입니다. 팀 명세 승인으로 읽지 않습니다. 서블릿 컨텍스트가 `/api/v1`이므로 아래 경로 앞에 그 prefix가 붙습니다.

컨트롤러는 `creator/adapter/in/web/CreatorController`, `creator/adapter/in/web/admin/AdminCreatorApplicationController`입니다. 신청·심사는 `CreatorApplicationService`가 `CreatorUseCase`와 `CreatorReviewUseCase`를 구현합니다. 조회는 `AdminCreatorApplicationQueryAdapter`, 저장은 `CreatorApplicationPersistenceAdapter`와 `CreatorQualificationPersistenceAdapter`입니다. 탈퇴 완료 이벤트는 `CreatorWithdrawalListener`가 받습니다.

| 기능 | 메서드 | 경로 | 정상 |
| --- | --- | --- | --- |
| 관리자 목록 | GET | `/admin/creators/apply` | 200 배열 |
| 대기 건수 | GET | `/admin/creators/apply/count` | 200 |
| 심사 | PATCH | `/admin/creators/apply/{applicationId}` | 200 |
| 회원 신청 | POST | `/creators/apply` | 201 |
| 본인 조회 | GET | `/me/creator` | 200 |

`applicationId`는 신청 회차의 공개 UUID입니다. 회원 ID나 내부 BIGINT가 아닙니다. 형식이 잘못된 UUID는 400 `INVALID_INPUT`, 형식은 맞지만 없는 UUID는 404 `CREATOR_APPLICATION_NOT_FOUND`입니다. 목록·count·본인 조회는 CSRF를 붙이지 않습니다. 신청과 심사는 쿠키 `XSRF-TOKEN`과 헤더 `X-XSRF-TOKEN`이 같아야 합니다. 비인증은 401 `UNAUTHORIZED`, CSRF 실패는 403 `INVALID_CSRF_TOKEN`, 역할 실패는 403 `FORBIDDEN`입니다. 회원 쓰기·조회는 재동의 필요 시 403 `TERMS_RECONSENT_REQUIRED`입니다. 인증이 CSRF보다 앞입니다. 다른 로그인에서 온 일치하는 쿠키·헤더 쌍의 세션 바인딩은 검증하지 않았습니다.

오류 본문은 `{ "status", "code", "message" }`입니다. 크리에이터 코드는 `CreatorErrorCode`입니다.

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | `INVALID_INPUT` | 목록 status 생략이 아닌 빈 값·중복·허용 외 값, JSON boolean이 아닌 `approve`, 승인인데 `rejectReason`이 null이 아님, 도메인 입력 오류 |
| 401 | `UNAUTHORIZED` | 회원 또는 관리자 인증 없음 |
| 403 | `FORBIDDEN` | 비활성 관리자, STAFF의 접근(경로 단위), 심사 권한이 없는 관리자 |
| 403 | `INVALID_CSRF_TOKEN` | 쓰기에서 CSRF 누락 또는 불일치 |
| 403 | `TERMS_RECONSENT_REQUIRED` | 회원 필수 약관 재동의 필요 |
| 404 | `CREATOR_APPLICATION_NOT_FOUND` | 없는 공개 UUID |
| 409 | `ALREADY_REVIEWED` | PENDING이 아닌 신청을 다시 심사 |
| 409 | `CREATOR_APPLICATION_NOT_REVIEWABLE` | 제재 회원, 이미 자격 있음, 비식별화, 조건부 갱신 실패 후의 심사 불가 |
| 409 | `ALREADY_PENDING` | 그 회원의 PENDING이 있음 |
| 409 | `ALREADY_CREATOR` | 자격이 있는데 신청 |
| 409 | `CREATOR_APPLICATION_NOT_ALLOWED` | ACTIVE가 아닌 계정의 신청 |

DB 예외와 트랜잭션 예외는 500 `INTERNAL_SERVER_ERROR`와 고정 문구로 응답하고, 로그에는 예외 클래스 이름만 남깁니다. SQL과 토큰, 신청 원문은 응답에 넣지 않습니다.

**목록.** `status`를 생략하면 PENDING입니다. `REVIEWED`는 APPROVED와 REJECTED입니다. 정렬은 `submitted_at DESC, id DESC`입니다. 검색과 페이지는 없습니다. 항목은 공개 UUID `id`, `applicant`(`username`, `nickname`, `profileImageUrl`. 신청자 id는 없음), `category`, `channelUrl`, `intro`, `plan`, `status`, `reviewable`, `submittedAt`, `reviewedAt`, `rejectReason`입니다. `channelUrl`, `profileImageUrl`, `reviewedAt`, `rejectReason`은 없을 수 있습니다. 보이는 조건은 `redacted_at IS NULL`, `users.deleted_at IS NULL`, 회원 상태가 ACTIVE · SUSPENDED · BANNED입니다. `reviewable`은 PENDING이고 회원이 ACTIVE이며 `creators` 행이 없을 때입니다. 제재 회원의 PENDING은 목록과 count에 들어가고 `reviewable`은 false입니다. 탈퇴 유예·완료는 둘 다에서 빠집니다. count는 `{ "pendingCreatorApplications": N }`이고, 심사 가능 건수와 같지 않을 수 있습니다.

**심사.** 요청 본문은 DTO 바인딩 대신 `CreatorRequestJson`이 원문을 읽습니다. `approve`가 JSON boolean이 아니거나 같은 키가 두 번이면 400입니다. 숫자·문자열로의 강제 변환과 중복 키를 막기 위한 선택이며, 공통 Jackson 설정은 바꾸지 않습니다. 승인은 `{ "approve": true }`입니다. `rejectReason`은 빼거나 null입니다. 빈 문자열은 거절합니다. 반려는 `{ "approve": false, "rejectReason": "..." }`입니다. 사유는 양끝 공백(Java `isWhitespace` · `isSpaceChar` · U+0085)을 빼고, 비어 있으면 안 되며, 200 Unicode 코드 포인트를 넘기면 자르지 않고 400입니다. 활성 SUPER_ADMIN과 OPERATOR만 심사합니다. 같은 트랜잭션에서 회원 행을 잠그고 관리자 심사 잠금을 잡은 뒤, PENDING이고 비식별화가 아닌 행만 조건부 UPDATE합니다. 승인이면 자격과 APPROVED 이력 1건을 넣습니다. 반려는 신청만 REJECTED로 바꿉니다. 감사 로그는 `APPROVE_CREATOR_APPLICATION` 또는 `REJECT_CREATOR_APPLICATION`, `target_type=CREATOR_APPLICATION`, `target_id`는 내부 BIGINT입니다. `reason`과 `detail`은 null이라 반려 사유 원문을 복제하지 않습니다. 로그 기록이나 응답용 재조회가 실패하면 트랜잭션이 함께 롤백됩니다. 동시에 두 심사가 오면 한 건은 200, 다른 건은 409이고 자격·이력·감사 로그는 성공한 심사만 남습니다. 승인은 계좌가 있어야 하고, 없으면 신청 행을 바꾸기 전에 409 `PAYOUT_ACCOUNT_REQUIRED`입니다. 반려는 계좌 없이 가능하며 재신청에는 신규 신청과 같은 계좌 등록 요건을 적용합니다. 승인 트랜잭션은 이름 `일반` 등급을 자격에 연결합니다. 수수료율 기본값은 0.30이며 임시 정책입니다. 그 등급이 없으면 500 `DEFAULT_CREATOR_GRADE_NOT_FOUND`로 승인·자격·감사 로그가 함께 롤백됩니다. 이미 있는 크리에이터의 `grade_id`는 덮어쓰지 않습니다. 화면의 `claimSubmit`은 이 잠금과 별개로, 같은 클릭에서 두 번째 요청을 보내지 않게 합니다.

**회원 신청.** 본인 인증만 사용하고 `userId`는 본문에 없습니다. `category`는 `CAFE` · `FOOD` · `TRAVEL` · `CULTURE` · `ETC`입니다. `intro`는 같은 양끝 공백을 뺀 뒤 Java `String.length()` 10 이상입니다. `plan`은 필수입니다. `channelUrl`은 비우면 null이고, 있으면 http 또는 https 절대 주소입니다. 그 주소로 접속하거나 외부 검증 요청을 보내지 않습니다. 회원당 PENDING은 부분 UNIQUE입니다. 비활성 회원, 기존 자격, 대기 신청 검사를 통과한 뒤에 계좌가 없으면 409 `PAYOUT_ACCOUNT_REQUIRED`입니다. 응답은 201과 신청 DTO입니다.

**본인 조회.** `status`는 자격이 있으면 자격 이름(APPROVED 또는 SUSPENDED), 없으면 최신 신청 상태, 신청도 없으면 NONE입니다. `application`은 최신 회차 또는 null입니다. `history`는 `submitted_at DESC, id DESC`이고 최신 회차를 포함합니다. `account`는 등록 계좌의 `bank`, `accountNumberMasked`, `holder`, `updatedAt`이고 없으면 null입니다. 평문 계좌번호는 없습니다. `feeRate`는 자격에 연결된 등급의 수수료율입니다. 값은 0 이상 1 이하 소수이고, 자격이 없거나 등급이 없으면 null입니다. 등급 이름과 등급 id는 응답에 넣지 않습니다. 암호화 키 오류나 복호화 실패는 500 `PAYOUT_ACCOUNT_UNAVAILABLE`이며 계좌 없음으로 바꾸지 않습니다. 다른 회원을 조회하는 API는 없습니다.

**테이블 (`V51__create_creator_application_tables.sql`).** 신청 회차와 자격을 나누고 등급 seed는 없습니다.

- `creator_applications`: 내부 BIGINT, 공개 UUID `public_id`, `user_id`, 분야·소개·계획·`channel_url`, 상태, `submitted_at`, `reviewer_admin_id`, `reviewed_at`, `rejection_reason`, `redacted_at`. PENDING은 심사자와 심사 시각이 없고, 그 외는 둘 다 있습니다. 반려 사유는 REJECTED이고 아직 비식별화가 아닐 때만 있습니다. 회원당 PENDING UNIQUE, 이력 인덱스 `(user_id, submitted_at DESC, id DESC)`.
- `creators`: 회원당 1건. `approved_application_id`와 `user_id`가 그 회원의 신청을 함께 가리킵니다. FK는 신청이 APPROVED인 것까지 보장하지 않고, 승인과 자격 생성은 한 트랜잭션의 애플리케이션 검증입니다. `grade_id`는 null 허용이고 이 마이그레이션은 등급 seed가 없습니다. 상태 CHECK는 APPROVED · SUSPENDED입니다.
- `creator_grades`: 이름 UNIQUE, `fee_rate`는 0 이상 1 이하 `NUMERIC(5,2)`. `V202612071600__seed_default_creator_grade.sql`이 이름 `일반`, 수수료율 0.30을 없을 때만 넣습니다. 0.30은 임시 정책입니다. 구매에 저장된 수수료 스냅샷은 바꾸지 않습니다.
- `creator_status_histories`: 자격 변경 이력. `changed_by`는 관리자, `application_id`는 신청 회차입니다. 최초 승인만 현재 만들고, 반려는 만들지 않습니다. 삭제는 RESTRICT입니다.
- `admin_action_logs`: 기존 테이블. 행동과 대상 타입은 위와 같습니다.

**정산 계좌 (`V202612071500__create_payout_accounts.sql`).** 회원당 1행이고 `user_id` UNIQUE, `users` FK는 ON DELETE RESTRICT입니다. 은행명은 화면의 정식 이름입니다. 계좌번호는 AES-256-GCM 암호문과 12바이트 IV만 저장하고 평문과 주민등록번호는 없습니다. 키는 환경 변수 `PAYOUT_ACCOUNT_ENCRYPTION_KEY`(Base64 32바이트)이며 JWT 비밀과 분리합니다. 키가 없거나 잘못되면 앱 기동은 되고 계좌 처리만 500 `PAYOUT_ACCOUNT_UNAVAILABLE`입니다. 조회는 끝 4자리만 남긴 마스킹입니다. 등록과 변경은 PUT 200이고 삭제는 없습니다. 회원 계정의 인증·인가를 적용하며 크리에이터 자격 SUSPENDED 상태에서도 본인 계좌를 바꿀 수 있습니다. 계좌 변경은 크리에이터 자격에 영향을 주지 않습니다. 저장 트랜잭션에서 user 모듈의 공개 입력 포트로 회원 행을 잠급니다. 잠금은 커밋까지 유지되며 UNIQUE는 회원당 한 행을 보장합니다. 예금주 실명 확인은 하지 않습니다. 정산 마감 테이블은 5.2.6의 별도 마이그레이션에서 생성합니다.

**탈퇴.** 완료 이벤트의 같은 트랜잭션(`Propagation.MANDATORY`)에서 그 회원의 아직 비식별화가 아닌 신청을 고칩니다. `category`, `intro`, `plan`, `channel_url`, `rejection_reason`을 비우고 `redacted_at`을 신청·심사 시각보다 이른 값으로 두지 않습니다. 공개 UUID, 상태, 신청·심사 시각, 심사자, 자격, 감사 로그는 남습니다. `redacted_at IS NULL` 조건이라 다시 실행해도 이미 지운 행을 다시 쓰지 않습니다. 보존 기간은 정하지 않았습니다.

**인증.** 회원은 카카오·Google OAuth입니다. 이메일·비밀번호 회원 로그인은 없습니다. 관리자 세션 쿠키와 회원 토큰 쿠키는 다릅니다. 오류 코드는 `domain/CreatorErrorCode`이고, 입력 오류는 `BusinessException`으로 던집니다. 저장된 행이 불변식을 깨면 500이며 입력 오류로 바꾸지 않습니다.

#### 사용자 제재·콘텐츠 관리 구현 현황 (2026-11-26)

아래 내용과 공통 청사진 5.8은 실제 코드와 이번 작업의 구현 기준을 기록합니다. 팀 전체 정책 합의나 외부 API 명세 공유가 완료되었다는 뜻은 아닙니다.

- `moderation`은 제재 이력을, `user`는 계정 상태와 정지 만료일을 관리합니다. 상태 변경은 공개 Input Port로 요청하며, `feed`의 게시물·댓글 숨김도 공개 `FeedModerationUseCase`로 처리합니다. `admin`은 작업 로그를 담당합니다.
- 프론트 유형 `WARNING · SUSPEND_7 · SUSPEND_30 · BAN`을 명령 경계에서 도메인 `WARNING · SUSPEND · BAN`과 168/720시간으로 변환합니다. WARNING은 계정을 바꾸지 않고, 기간 정지는 SUSPENDED와 만료일, 영구 정지는 BANNED와 NULL 만료일을 저장합니다. 탈퇴 진행·완료 계정에는 신규 제재를 허용하지 않습니다.
- 반복 경고는 별도 이력으로 보존합니다. 유효한 기간 정지 중 추가 기간 정지와 유효한 BAN 중 추가 이용 제한은 409입니다. BAN 전환은 기존 기간 정지를 `SUPERSEDED_BY_BAN`으로 종료하고 원래 만료일·사유를 보존합니다. 특정 제재 해제는 `REVOKED`, 자동 만료는 `EXPIRED`로 구분합니다. 다른 유효한 이용 제한이 있으면 ACTIVE로 복구하지 않습니다.
- 로그인·Access Token 인증·토큰 발급 및 재발급에서 현재 계정을 확인합니다. 만료된 기간 정지는 `UserSuspensionExpiryCheckEvent`의 동기 리스너가 `SanctionUseCase.expireDue`로 확인합니다. `user → moderation` 직접 의존이나 별도 만료 스케줄러는 추가하지 않았습니다. 토큰 쓰기는 사용자 행을 먼저 잠그며, 제재 시 모든 Refresh Token 폐기는 `UserStatusChangedEvent`의 AFTER_COMMIT 리스너가 별도 트랜잭션에서 수행합니다.
- 게시물은 삭제되지 않은 모든 공개 범위와 숨김 상태를 관리자 목록에 포함합니다. 숨김·복구는 기존 `visibility`를 바꾸지 않고 `hidden_at`만 변경합니다. 작성자·관리자는 숨김 콘텐츠를 조회할 수 있고, 다른 사용자와 비회원에게는 404입니다. 숨긴 게시물의 신규 댓글·좋아요·북마크와 숨긴 댓글의 신규 답글·좋아요를 막고 기존 데이터는 보존합니다.
- 업무 변경·신고 처리 결과·관리자 작업 로그는 같은 트랜잭션입니다. 직접 처리로 신고를 자동 종료하지 않으며, 신고 처리에서는 선택한 신고만 종료합니다. 멱등 숨김·복구에는 작업 로그를 중복 기록하지 않습니다. 제재·숨김 사유는 필수, 해제·복구 사유는 선택이며 각각 최대 200 Unicode 코드 포인트입니다.
- V14는 `admins`, `admin_action_logs`, V15는 `user_sanctions`, V16은 users의 BANNED CHECK 확장을 담당합니다. 원인 신고는 신규 테이블의 nullable 참조로 보존하고, 제재의 원인 신고 UNIQUE는 해제 후에도 유지합니다. 미종료 이용 제한 UNIQUE는 `ended_at IS NULL`이며 현재 시각을 인덱스 조건으로 사용하지 않습니다. 기존 V1~V13과 신고 스냅샷·V13 부분 UNIQUE는 변경하지 않았습니다.
- 컬렉션, 관리자 계정 프로비저닝과 다중 인스턴스 세션 정책, 경고 알림, 사용자 상세·제재 이력 전용 화면, 페이지네이션과 기간 연장은 후속 범위입니다.

신고 목록은 `?status=PENDING|RESOLVED`이고 응답은 배열입니다. 공통 목록 규칙의 `page · size`는 이 화면에 페이지가 생기기 전까지 쓰지 않습니다. 정렬은 접수 시각 내림차순, 같으면 id 내림차순입니다. 저장 상태와 처리 액션은 분리합니다. 상태는 `PENDING · RESOLVED`, 액션은 `DISMISS · HIDE_CONTENT · SANCTION_USER`입니다. 도메인의 게시물 대상은 `FEED`이고 관리자 응답에서만 `POST`로 바꿉니다. 기각·사용자 제재·게시물 및 댓글 숨김을 저장합니다. 기각은 선택한 신고만 `SELECT … FOR UPDATE`로 잠그고, 그 행이 아직 `PENDING`일 때만 `RESOLVED`로 바꿉니다. 같은 대상의 다른 대기 신고, 이미 완료된 행, 처리 중에 새로 들어온 신고는 바꾸지 않습니다. 같은 신고를 동시에 기각하면 한쪽만 성공하고 다른 쪽은 409 `ALREADY_RESOLVED`입니다. 사용자 제재는 `SanctionUseCase`, 게시물·댓글 숨김은 `FeedModerationUseCase`를 재사용합니다. 컬렉션 숨김·제재만 501 `REPORT_ACTION_NOT_SUPPORTED`로 대기에 남습니다. mock도 어떤 액션이든 선택한 신고만 닫습니다. 대상 미리보기는 신고 id마다 따로 만듭니다. 같은 대상이라도 신고마다 저장된 `snapshot`을 유지하고, 현재 글을 읽을 때는 대상 종류별로 한 번씩 조회합니다. `target.text`는 스냅샷 첫 줄이고, 스냅샷이 없으면 현재 첫 줄, 그것도 없으면 상태별 안내입니다. `target.imageUrl`은 스냅샷에 저장된 이미지만 쓰고 현재 내용으로 채우지 않습니다. 저장된 이미지가 없으면 증거 사진 첫 장입니다(#362). **`target.images`는 신고 증거 사진(`report_media`, #362)의 `{url, order}` 배열**입니다. `url`은 서명 주소, `order`는 스냅샷 글의 `[사진 n]` 번호(`report_media.sort_order`, 사진과 텍스트를 합친 항목 순서)이고 번호 순입니다. 관리자 화면은 이 번호로 글과 사진을 맞춰 봅니다. 접수 때 사진 id를 읽은 뒤 사진이 지워져 `report_media` 기록이 FK 위반(23503)이면 신고 전체를 되돌리고 404 `REPORT_TARGET_NOT_FOUND`입니다. `ReportEvidenceMediaAdapter`가 `report_media` · `media_files.storage_key`(업로드 확인된 사진만)를 읽고(6.1), 서비스가 media의 `MediaDownloadUseCase.feedPhotoUrls`로 한 번에 서명합니다(1시간 유효, moderation → media). 작성자가 게시물을 지워도 처리 전까지 볼 수 있고, 처리 뒤 정리된 사진은 빠집니다. 사진이 없으면 빈 배열입니다. `target.link`는 `visibility`가 `LIVE`일 때만 둡니다. `target.snapshot`은 저장된 원문 `{text, imageUrl}`이고 비어 있으면 null입니다. 현재 글을 복사해 채우지 않습니다. 컬럼은 기존 `snapshot TEXT`입니다. 회원 접수가 저장하는 전체 본문 스냅샷은 `{text, imageUrl: null, reportedUserId, textScope:"FULL"}`입니다. 게시물은 feed의 `FeedEvidenceQueryUseCase`가 이어 준 본문 + `[사진 n]` · `[텍스트 n]` 항목 줄을 `text`로 저장하고 `textFormat:"FEED_ITEMS"`를 붙입니다(#362). 댓글과 #362 이전 게시물 스냅샷에는 `textFormat`이 없습니다. `text`가 null이면 본문 누락이고 빈 문자열은 빈 본문입니다. 이미지는 넣지 않고 비교하지 않습니다. 저장한 스냅샷은 글이 바뀌거나 신고를 기각해도 고치지 않습니다. 응답 `reportedUser.id`는 게시물·댓글 행이 있으면 그 `user_id`이고 숨김·소프트 삭제도 같습니다. 행이 없으면 스냅샷의 `reportedUserId`를 쓰며, 대상 id를 작성자 id로 쓰지 않습니다. `textScope`는 관리자 응답과 접수 응답 어디에도 넣지 않습니다. `target.current`는 `LIVE`·`HIDDEN`일 때만 `{text, imageUrl: null}`이고, `DELETED`·`UNAVAILABLE`이면 null입니다. 게시물·댓글의 `current.text`는 현재 본문 전체이고, 회원은 `닉네임 (@username)`입니다. 값은 비교용으로 자른 문자열이 아니라 조회한 원문입니다. `target.modified`는 `true`·`false`·`null`이고 **글만 비교합니다**(한마디가 같고 사진만 바꾸면 `false`). 게시물·댓글에서 `textScope`가 정확히 `"FULL"`이면 본문 전체를 비교합니다. `textFormat`이 `"FEED_ITEMS"`인 게시물 스냅샷은 본문이 아니라 feed가 같은 형식으로 이어 준 지금 글(`evidenceOf(feedIds)`로 목록 한 번에 조회)과 비교하고, `current.text`도 그 글입니다. 지금 글을 받지 못하면 null입니다. 평문 스냅샷, `textScope`가 없는 스냅샷, null, `"FULL"`이 아닌 값은 첫 줄만 비교합니다. 회원은 표시 이름의 첫 줄만 비교합니다. 컬렉션과 이미지는 비교하지 않아 null입니다. 스냅샷이 없거나 본문이 누락됐거나 현재 본문을 읽을 수 없거나 스냅샷을 해석할 수 없으면 null입니다. 양쪽이 빈 문자열이면 false이고, 한쪽만 빈 문자열이면 true입니다. 비교 전에 CRLF와 단독 CR을 LF로 맞추고 본문 양끝 공백만 제거합니다. 중간 공백, 빈 줄, 대소문자, HTML, Markdown은 유지합니다. `false`는 그 범위의 글이 지금과 같다는 뜻입니다. `target.visibility`는 `LIVE · HIDDEN · DELETED · UNAVAILABLE`입니다. `deleted_at`이 있으면 `DELETED`이고 현재 글은 비웁니다. `hidden_at`만 있으면 `HIDDEN`이며 현재 글은 보여 주고 링크는 없습니다. 행이 없거나 컬렉션이면 `UNAVAILABLE`이고 "삭제됨"으로 쓰지 않습니다. 알려진 삭제 안내는 게시물·댓글 "삭제된 …", 사용자 "탈퇴한 사용자"입니다. `handled_by`에는 과거 데이터 검증 없는 FK를 추가하지 않았습니다. 신고 결과·제재·숨김·관리자 작업 로그는 같은 트랜잭션으로 저장하고, 알림 발송은 구현하지 않았습니다.

회원 접수 `POST /reports`는 `ReportService`가 처리합니다. 로그인 회원(`LoginUser`)만 호출하고, 신고자 id는 요청 본문이 아니라 인증 주체에서 읽습니다. 본문에 신고자 · 작성자 · 본문 · 이미지를 넣어도 저장하지 않습니다. 로그인하지 않으면 401이고, POST의 CSRF와 필수 약관 재동의는 기존 필터를 그대로 탑니다. 컨트롤러 경로는 `/reports`이고 서블릿 `/api/v1`과 겹치지 않아 공개 주소는 `/api/v1/reports`입니다. 요청은 `{targetType, targetId, reason, detail}`입니다. `targetId`는 게시물이면 공개 id(UUID, 컨트롤러가 `FeedAccessQueryUseCase.idOf`로 내부 id로 바꿈, 없으면 404 `REPORT_TARGET_NOT_FOUND`), 댓글이면 댓글 id 숫자 문자열입니다(#200). 응답의 `targetId`는 요청에 보낸 값 그대로라 게시물 내부 id를 내보내지 않습니다. `targetType`은 `POST`와 `FEED`를 게시물로 받고 `COMMENT`만 댓글입니다. 응답 201은 `{id, targetType, targetId, reason, status, createdAt}`이고 게시물은 `POST`, 상태는 `PENDING`입니다. 스냅샷 · 상세 · 작성자는 응답에 없습니다. 접수 사유는 `SPAM · ABUSE · IMPERSONATION · COPYRIGHT · INAPPROPRIATE · ETC`만 받습니다. `reports.reason` 컬럼은 문자열이라 이 목록으로 바꾸지 않았고, 관리자 목록은 기존 다른 문자열도 그대로 보여 줍니다. 상세는 선택이고 `ETC`만 필수입니다. 공백만 있으면 빈 값이며 500자(코드 포인트)를 넘으면 400 `REPORT_DETAIL_TOO_LONG`입니다. 관리자 처리 메모 200자와는 별개입니다. 대상은 있고, 삭제 · 숨김이 아니고, 현재 회원이 볼 수 있어야 합니다. 볼 수 있는지는 게시물 상세 열람과 같은 기준(`Feed.ensureReadable`)이고, 접수 서비스가 feed의 `FeedAccessQueryUseCase.isReadableBy`에 물어봅니다(#178). 그래서 팔로워는 `FOLLOWERS` 게시물과 그 댓글을 신고할 수 있고, 팔로우를 끊으면 다음 신고부터 404입니다. 작성자 본인 글은 공개 범위와 관계없이 조회한 뒤 400 `SELF_REPORT`로 거절합니다. 없거나 볼 수 없으면 둘 다 404 `REPORT_TARGET_NOT_FOUND`이고 작성자 · 본문을 알려 주지 않습니다. 댓글은 부모 게시물도 같은 조건으로 볼 수 있어야 하고, 자기 신고 여부는 댓글 작성자 id로 판단합니다. 상위 게시물 작성자는 타인의 댓글을 신고할 수 있습니다. 알 수 없는 공개 범위는 아무도 신고할 수 없습니다. 볼 수 있는지 확인은 자기 신고 확인보다 먼저라, 볼 수 없는 글의 작성자가 `SELF_REPORT`로도 드러나지 않습니다. moderation은 `follows`를 직접 읽지 않습니다(6.2에 moderation → social이 없음). 판단을 feed 한 곳에 둬서 차단(#179) 같은 규칙이 생겨도 신고가 따로 고칠 필요가 없습니다. 회원 · 컬렉션은 400 `INVALID_REPORT_TARGET`입니다. 같은 신고자 · 대상 · `PENDING`이 있으면 사유가 달라도 409 `DUPLICATE_REPORT`입니다. 앱의 `existsPending`과 부분 유니크 인덱스 `ux_reports_pending_reporter_target`(V13, `reporter_id, target_type, target_id`, `status = 'PENDING'`)가 같이 막고, 그 인덱스 위반(`SQLState 23505`)만 중복으로 바꿉니다. V7과 약관 V12는 수정하지 않습니다. 같은 신고자·대상의 `PENDING`이 이미 둘 이상이면 V13 적용은 실패하고, 기존 행·스냅샷·처리 이력은 지우거나 바꾸지 않습니다. 그 데이터가 확인되면 배포를 보류합니다. `RESOLVED` 뒤에는 같은 대상을 새 행으로 다시 신고할 수 있고, 이전 행과 스냅샷은 다시 열지 않습니다. 대상 조회는 `ReportTargetLookupPort`를 JDBC로 구현하고 feed · social 엔티티를 주입하지 않습니다. 조회는 없음 · 삭제 · 숨김 · 알 수 없는 공개 범위만 거르고 공개 범위 판단은 하지 않으며, 댓글이면 상위 게시물 id(`feedId`)를 함께 돌려줍니다. 두 검사는 역할이 다릅니다. feed의 `isReadableBy`는 **신고자가 그 게시물을 볼 수 있는지**이고, 신고 조회의 삭제 · 숨김 확인은 **그 게시물이 지금 신고 대상이 될 수 있는 상태인지**입니다. 그래서 작성자는 자기 숨김 게시물을 상세로 볼 수 있지만, 숨김 게시물은 누구도 신고할 수 없습니다(이미 관리자가 처리한 글). 스냅샷은 `ReportSnapshot.full`로 만든 뒤 `ReportSnapshotWriter`가 저장 트랜잭션 안에서 JSON으로 씁니다. **게시물 스냅샷 글은 feed의 `FeedEvidenceQueryUseCase.evidenceOf(feedId).fullText()`(본문 + `[사진 n] 한마디` · `[텍스트 n] 내용`)를 씁니다(#362).** 대상 조회가 읽는 `feeds.content`만 쓰면 #308 이후 본문 없이 한마디 · 텍스트만 쓴 글이 비어 저장됐기 때문입니다. 검사와 저장 사이에 게시물이 지워져 빈 값이면 404 `REPORT_TARGET_NOT_FOUND`. 댓글은 지금처럼 조회한 본문 그대로입니다. **게시물 사진은 증거로 기록합니다(#362):** 같은 트랜잭션에서 `evidence.mediaFileIds()`를 `report_media(report_id, media_file_id, sort_order)`(V56)에 스냅샷의 사진 순서대로 저장합니다. 사진 파일은 스냅샷에 복사할 수 없어 id를 남기고, media의 정리 스케줄러 · 사진 삭제 API가 처리 대기 신고의 사진을 지우지 않아 작성자가 게시물을 지워도 관리자가 확인할 때까지 남습니다. 외래키는 둘 다 `ON DELETE CASCADE`: 정리 스케줄러는 파일을 먼저 지워 RESTRICT로는 파일을 지키지 못하고, RESTRICT는 처리 뒤에도 사진을 영원히 남기기 때문입니다. 신고가 처리되면 사진은 다른 고아 사진처럼 정리되고 연결 줄도 함께 지워집니다. **보관 기간:** 처리되지 않은 신고도 접수 후 90일이 지나면 보존을 풀어(정리 · 삭제 API 조건의 `reports.created_at > now() - 90일`) 쌓인 신고 때문에 사진이 영원히 남지 않게 합니다. 개인정보처리방침에 "신고된 콘텐츠는 처리 완료 또는 접수 후 90일까지 보관" 문구가 필요한지는 팀이 확인합니다. 관리자 미리보기는 그 `snapshot` 컬럼을 신고 id마다 읽고, `textScope`가 정확히 `"FULL"`인 게시물 · 댓글만 전체 본문을 비교합니다. 관리자 숨김·제재 API는 구현되어 있으며 회원 신고 화면은 아직 없습니다.

---

### 통합 검색 · 장소 검색 (#364)

API 계약은 common_blueprint 5.20입니다.

- **컨트롤러는 검색 대상을 소유한 모듈에 둡니다.** `GET /search`는 경로가 하나지만 `type` 값마다 그 대상의 모듈이 받습니다: `@GetMapping(path = "/search", params = "type=user")`는 user, `type=post`는 feed, `type=collection`은 collection.
  - 세 모듈의 in-port를 부르기만 하는 검색 모듈(파사드)을 만들지 않는 이유: 1.3 #1(관리자 파사드)과 같은 문제가 생깁니다. 위임만 하는 계층이 생기고, 새 모듈과 의존 화살표 3개(6.2)가 늘어납니다. 공개 범위 규칙이 각 모듈에 있으므로 검색도 그 모듈에서 합니다.
  - `type`이 없거나 다른 값이면 맞는 컨트롤러가 없어 Spring이 `UnsatisfiedServletRequestParameterException`을 던집니다. `GlobalExceptionHandler`가 이를 400 `INVALID_INPUT`으로 바꿉니다(공통 모듈 변경이라 리뷰 필수, #367에서 추가).
- **유스케이스:** `UserSearchUseCase`(user) · `FeedSearchUseCase`(feed) · `CollectionSearchUseCase`(collection) · `MapPlaceSearchUseCase`(place). 검색 쿼리는 검색엔진(외부 시스템)으로 바꿀 수 있도록 out-port(`*SearchPort`)를 따로 두므로 Query 유스케이스에서 나눕니다(4.3 in-port 분리). place의 `PlaceSearchUseCase`는 링크 가져오기 매칭 전용이라 지도 장소 검색에 쓰지 않습니다.
- **SQL:** `pg_trgm` 확장과 자모 분해 생성 컬럼(`normalize(…, NFKD)`, 초성은 그 값에서 모음 · 받침을 `regexp_replace`로 지운 값)은 Flyway로 만듭니다. 장소 이름은 `V202612040923__add_place_name_search.sql`(`place_name_jamo` · `place_name_choseong`, #366)입니다. 사용자 · 게시물 · 컬렉션은 각 이슈에서 같은 방식으로 만듭니다. 다른 모듈 테이블(차단 · 팔로우 · 장소 이름)을 읽는 SQL은 `adapter/out/persistence/query/`에 둡니다(6.1).
- **검색 인덱스 (#370):** `V202612041250__add_search_trgm_indexes.sql`이 찾는 곳마다 trigram GIN 인덱스(`gin_trgm_ops`)를 만듭니다: 장소 `name_jamo` · `name_choseong`, 컬렉션 `title_jamo`(초성 `title_choseong`은 #410 마이그레이션), 게시물 `lower(feeds.content)` · `lower(feed_notes.content)` · `lower(feed_photos.caption)` · 장소 이름 `regexp_replace(lower(name), '\s+', '', 'g')`. 사용자(`username`)는 측정값(회원 1,001명, p95 7ms 이하)이 낮아 두지 않습니다.
  - 인덱스는 **연산자 조건에만** 쓰입니다. 포함 일치는 `strpos(…) > 0` 대신 `LIKE '%…%'`, 오타는 `word_similarity(…) >= ?` 대신 `<%`로 씁니다. `OR`로 묶은 조건은 갈래 하나라도 함수 비교면 표 전체를 읽습니다. 순위 계산(ORDER BY)은 찾은 행에만 하므로 `strpos` · `word_similarity`를 그대로 씁니다.
  - 식 인덱스는 SQL의 비교식과 글자까지 같아야 쓰입니다. 비교식을 바꾸면 인덱스도 같은 마이그레이션에서 바꿉니다.
  - `LIKE` 패턴은 SQL 안에서 검색어의 `\` · `%` · `_`를 이스케이프해 만듭니다(`replace(replace(replace(q, '\', '\\'), '%', '\%'), '_', '\_')`). `String.formatted`로 조립하는 SQL(컬렉션)은 `%`를 `%%`로 씁니다.
  - `<%`는 DB 설정 `pg_trgm.word_similarity_threshold`(기본 0.6)로 후보를 고르므로, `AND word_similarity(…) >= ?`로 어댑터의 기준값을 한 번 더 겁니다. 기준값을 DB 설정보다 낮추면 DB 설정값이 적용됩니다.
  - trigram은 3글자 단위라 3글자 미만 검색어(자모 분해 컬럼은 자모 3자 미만: 초성 2자, 받침 없는 한 음절 `카`, 영문 1~2자)는 인덱스를 쓰지 못하고 표를 훑습니다.
  - 게시물은 테이블별 결과를 `UNION`하는 구조보다 지금 구조(하위 테이블은 hashed SubPlan, 게시물은 최신순으로 읽다가 50개에서 멈춤)가 빨랐습니다. 한국어 1~2음절 검색어는 인덱스를 못 쓰는데, `UNION`은 이때 멈추지 못하고 모두 모읍니다.
- **컬렉션 검색 구현 (#368):** `CollectionSearchController` → `CollectionSearchUseCase`(`CollectionSearchService`) → `CollectionSearchPort`(`query/CollectionSearchQueryAdapter`).
  - `V202612041106__add_collection_title_search.sql`이 `collections.title_jamo`(`collection_title_jamo` = `normalize(lower(title), NFKD)`에서 공백을 지운 값) 생성 컬럼을 만듭니다. 장소의 `place_name_jamo`와 본문은 같지만 모듈마다 함수를 따로 둡니다(collection 컬럼이 place 함수에 묶이지 않게).
  - 오타는 `word_similarity` 0.6(장소 검색과 같음).
  - 초성 · 입력 도중 받침(#410): 장소 검색과 같은 규칙입니다. `V202612041711__add_collection_title_choseong.sql`이 `collections.title_choseong`(`collection_title_choseong` = `title_jamo`에서 중성 · 종성을 지운 값) 생성 컬럼과 trigram GIN 인덱스 `ix_collections_title_choseong_trgm`을 만듭니다. 어댑터는 공유 커널 `HangulQueryPolicy`로 겹자음을 풀고 받침을 옮긴 값(`성숰` → `성수ㅋ`)을 만듭니다. 초성만 있는 검색어는 `title_choseong`과, 받침을 옮긴 값은 `title_jamo`와 `LIKE`로 비교합니다(모두 인덱스 사용). 초성 판별 · 완전 일치 순위 규칙은 장소 검색과 같습니다(#429). 같은 단계 안에서는 원래 검색어 일치가 먼저입니다.
  - 프로필 탭은 소유자 한 명이라 social `relationOf`를 부르지만, 검색은 소유자가 섞여 있어 `Visibility.allows` 규칙을 SQL로 옮겼습니다: PUBLIC은 모두, FOLLOWERS는 본인 · `follows`(보는 사람 → 소유자), PRIVATE는 본인, `user_blocks` 양방향 제외. 삭제 · 관리자 숨김 · 탐색 비노출(`is_listed = false`, 본인 것 포함) 제외, 소유자 ACTIVE.
  - 카드 값(표지 계산 포함)은 `CollectionQueryAdapter.CARD_COLUMNS` · `toSummary`를 같이 씁니다. 응답은 `CollectionResponse`(카드마다 소유자 · `isMine` · `isLocked`).
- **게시물 검색 구현 (#369):** `FeedSearchController` → `FeedSearchUseCase`(`FeedSearchService`) → `FeedSearchPort`(`query/FeedSearchQueryAdapter`).
  - 찾는 곳: `feeds.content` · `feed_notes.content` · `feed_photos.caption`(본문 나누기로 쓴 글도 본문으로 봄) · 게시물 장소 이름(`feed_places` → `places.name`, 삭제된 장소 제외). `lower(…) LIKE` 포함 일치(검색어의 `%` · `_` · `\`는 이스케이프)이고, 장소 이름은 이름 · 검색어 모두 공백을 지우고 비교합니다. 인덱스는 "검색 인덱스 (#370)"의 게시물 인덱스 네 개입니다.
  - 보이는 조건은 피드 목록과 같은 방법으로 만듭니다: 차단 · 팔로우는 social in-port(`blockedUserIds` · `getFollowingIds`)로 받고, 활동 중이 아닌 작성자는 `FeedAuthorStatusQueryPort.hiddenAuthorIds`(#103)로 받아 SQL에 넘깁니다. 내 글은 공개 범위 · 내 상태와 관계없이 넣고, 남의 글은 빼는 작성자가 아니면서 PUBLIC이거나 팔로우한 사람의 FOLLOWERS입니다. 빈 목록은 `IN ()`을 피하려고 없는 id `0`을 넣습니다(`ExcludedIds`와 같음).
  - 포트는 게시물 id를 최신순으로 돌려주고, 서비스가 `FeedRepository.findAllByIds`로 읽어 그 순서대로 다시 놓습니다. 응답은 피드 목록처럼 컨트롤러가 `FeedViewUseCase.viewsOf` → `FeedResponse`로 만듭니다.
  - SQL 통합 테스트는 `FeedSearchIntegrationTest`입니다(#370에서 추가).
- **의존:** 새 화살표는 없습니다. feed → place · social, collection → social은 이미 허용입니다. user는 social을 부를 수 없어 `user_blocks`를 조회 어댑터 SQL로 읽습니다(프로필과 같음).
- **사용자 검색 구현 (#367):** `UserSearchController` → `UserSearchUseCase`(`UserSearchService`) → `UserSearchPort`(`query/UserSearchQueryAdapter`).
  - 검색어: 앞뒤 공백을 지우고, 맨 앞의 `@` 하나를 뗀 뒤 소문자로 맞춥니다. 비면 포트를 부르지 않고 빈 목록입니다. 아이디는 영문 소문자로 저장하므로 자모 분해 · 생성 컬럼 · 마이그레이션이 없습니다.
  - 일치: `lower(username)`에 `strpos`를 씁니다. 아이디의 밑줄(`_`)이 `LIKE`에서는 와일드카드이기 때문입니다. 인덱스가 없어 `LIKE`로 바꿀 이유가 없습니다(#370). 같은 단계 안에서는 `lower(username) COLLATE "C"` 오름차순입니다(로케일과 관계없이 같은 순서).
  - 응답 항목은 프로필과 같은 `UserProfile` → `UserProfileResponse`(`isFollowing`은 `follows`를 매번 읽음, 본인이면 `isMe` true). 차단 사이는 빠지므로 `isBlocked`는 늘 false입니다. 본인도 결과에 나옵니다(프로필과 같은 기준).

## 4. 전체 패키지 트리와 모듈 내부 규칙

### 4.1 모듈 내부 표준 구조와 만드는 조건

```
<module>/
├── domain/
│   ├── model/          애그리거트 · 엔티티
│   ├── vo/             값 객체 (검증이 있는 값)
│   ├── policy/         여러 모델에 걸친 규칙, 계산
│   ├── event/          다른 모듈이 구독하는 도메인 이벤트
│   └── <Module>ErrorCode.java
├── application/
│   ├── port/
│   │   ├── in/         UseCase 인터페이스 (모듈의 입구)
│   │   └── out/        PersistencePort · QueryPort · 외부 시스템 Port
│   ├── service/        UseCase 구현, 트랜잭션 경계
│   └── dto/            Command · Query · Result (record)
└── adapter/
    ├── in/
    │   ├── web/        Controller + request/ + response/ (+ admin/)
    │   ├── websocket/  STOMP 핸들러 (conversation만)
    │   ├── event/      다른 모듈 이벤트 리스너          ← 추가
    │   └── scheduler/  @Scheduled 작업                 ← 추가
    └── out/
        ├── persistence/  Adapter + entity/ + repository/ + mapper/
        └── external/     <대상>/ 외부 API 어댑터
```

| 패키지 | 만드는 조건 | 만들지 않는 경우 |
| --- | --- | --- |
| `domain/model` | 상태 전이 · 불변식이 있는 애그리거트가 있을 때 (4.2 1단계) | 관계·로그 테이블만 있는 모듈 (`social`, `notification`) |
| `domain/vo` | 같은 검증이 두 곳 이상에서 필요하거나, 원시 타입으로는 의미가 드러나지 않을 때 (`CollectionPrice`, `FeeRate`, `Username`) | 검증 없는 단순 값 |
| `domain/policy` | 규칙이 **여러 모델에 걸치거나, 다른 모듈의 데이터를 입력값으로 받아야 할 때** (`CollectionAccessPolicy`, `VisitOrderOptimizer`) | 모델 하나의 메서드로 충분한 규칙 |
| `domain/event` | 다른 모듈(또는 커밋 후 비동기 작업)이 반응해야 할 때 | 같은 서비스 안에서 이어서 처리하면 되는 일 |
| `application/dto` | in-port가 있으면 항상 | |
| `port/out` 외부 Port | 외부 시스템을 호출할 때 | 다른 **모듈**을 호출할 때 (그 모듈의 in-port를 바로 씀, 6.1) |
| `adapter/in/web/admin` | 그 모듈에 관리자 API가 있을 때 | |
| `adapter/out/persistence/mapper` | 자식이 있는 애그리거트처럼 변환이 10줄을 넘을 때 | 단순 변환은 JPA 엔티티의 `from(domain)` / `toDomain()` 메서드로 |
| `adapter/out/external/<대상>` | 외부 API 하나마다 | |

### 4.2 domain 모델과 JPA 엔티티 분리 기준

| 단계 | 기준 | 구조 | 해당 테이블 |
| --- | --- | --- | --- |
| **1. 분리** | 상태 전이 · 금액 계산 · 권한 규칙이 있음 | `domain/model` + `persistence/entity` + 변환 | users, feeds, comments, places, saved_places, collections(+places·versions), collection_purchases, plans(+items·reservations), payments, refunds, creator_settlements, creators, creator_payout_accounts, import_jobs, conversations(+members), messages, media_files, reports, user_sanctions, refresh_tokens, terms, user_map_category_settings(도메인 모델 `MapCategoryChips`, 영속은 JdbcTemplate) |
| **2. 모델 없음** | 규칙이 "있다/없다", "추가만" 수준 | domain 모델 없이 **포트 메서드가 원시값·dto를 받음** (`follow(followerId, followeeId)`). JPA 엔티티는 adapter 안에만 | follows, user_blocks, feed_likes, comment_likes, feed_bookmarks, notifications, user_settings, user_interests, user_terms_agreements, user_social_accounts, creator_status_histories, place_external_refs, import_extraction_runs, admin_action_logs, collection_ratings(JdbcTemplate. 컬렉션당 회원 하나, 환불 완료 시 삭제. 도메인 모델 없음) |
| **3. 금지** | — | JPA 엔티티를 application이나 domain에서 쓰는 것 | 전부 |

- 2단계 테이블에도 규칙이 생기면(예: 알림 묶음 처리) 그때 1단계로 올립니다.
- 2단계여도 **JPA 엔티티는 adapter 밖으로 나가지 않습니다.** 이것만 지키면 나중에 모델을 추가해도 application의 시그니처만 바뀝니다.

### 4.3 UseCase · Service · Port 개수 기준

| 대상 | 기준 | 예 |
| --- | --- | --- |
| in-port | **애그리거트(리소스)마다 Command 1개 + Query 1개**에서 시작. 흐름 중심 기능은 기능 이름 하나 | `PlanCommandUseCase`, `PlanQueryUseCase`, `LoginUseCase` |
| in-port 분리 | 메서드가 8개를 넘거나, 특정 메서드만 외부 시스템이 필요할 때 | `PlanRouteUseCase`(길찾기 필요)를 `PlanQueryUseCase`에서 분리 |
| 다른 모듈 전용 in-port | 누가 쓰는지 드러나도록 이름으로 구분 | `UserCounterUseCase`(social·feed), `PurchaseSettlementUseCase`(settlement) |
| service | in-port 하나당 구현 하나. 서비스끼리 서로 호출하지 않음 (공통 로직은 domain으로) | `PlanCommandService` |
| PersistencePort | **애그리거트마다 1개** (조회·저장·삭제를 한 인터페이스에) | `PlanPersistencePort` |
| QueryPort | **모듈마다 1개**, 화면 조회 전용. 커지면 화면 단위로 분리 | `PlanQueryPort` |
| 외부 Port | 외부 시스템(역할)마다 1개 | `WeatherPort`, `PaymentGatewayPort` |
| dto | Command · Query · Result는 필요한 것만. **Request와 Result가 같아도 Request/Response는 따로** (API 계약과 유스케이스가 따로 바뀜) | `CreatePlanCommand`, `PlanDetailResult` |

모듈 `terms`처럼 기능이 작으면 in-port 하나(`TermsUseCase`), 서비스 하나, PersistencePort 하나로 끝납니다.

### 4.4 전체 패키지 트리

> 각 모듈의 주요 클래스만 적었습니다. `plan`, `route`, `collection`, `payment`, `settlement`, `placeimport`, `conversation`은 5장에 상세 트리가 있습니다.
> `adapter/out/persistence`는 4.1 구조를 따르므로 특별한 것만 적습니다.

```
backend/src/main/java/com/pickong/
├── PickongApplication.java
│
├── common/                                   # 범용 기능만 (4.5)
│   ├── domain/                               # 공유 커널: Visibility, ViewerRelation, GeoPoint, BoundingBox
│   ├── error/                                # ErrorCode(interface), BusinessException, ErrorResponse, GlobalExceptionHandler
│   ├── web/                                  # CursorRequest, CursorPage<T>, PageResult<T>, @CurrentUser 리졸버
│   ├── security/                             # LoginUser, AdminPrincipal, AccessTokenVerifier(interface)
│   ├── persistence/                          # BaseTimeEntity, JpaConfig, PostGIS 변환기
│   ├── throttle/                             # CallSpacer: 같은 키를 쓰는 외부 API 호출 사이 최소 간격 (모듈을 넘어 공유, #629)
│   ├── websocket/                            # WebSocketConfig (/ws → 실제 /api/v1/ws, /app, /user, simple broker, heartbeat, 허용 Origin),
│   │                                         # UserPushRelay(Redis 또는 서버 안 전달), StompExceptionHandler(공통 오류 → /user/queue/errors)
│   └── config/                               # AsyncConfig(작업별 Executor), SchedulingConfig, ClockConfig, OpenApiConfig
│
├── auth/
│   ├── domain/model/RefreshToken.java        # 만료 · 폐기 · 로테이션 · 재사용 감지 시 family 폐기
│   ├── application/
│   │   ├── port/in/                          # SignUpUseCase, LoginUseCase, TokenUseCase, PasswordResetUseCase
│   │   ├── port/out/                         # RefreshTokenPersistencePort, SocialAccountPort,
│   │   │                                     # TokenIssuerPort, PasswordHasherPort, PasswordResetTokenPort, MailSenderPort
│   │   ├── service/
│   │   └── dto/
│   └── adapter/
│       ├── in/web/AuthController.java
│       ├── in/security/                      # SecurityConfig(회원 체인), JwtCookieAuthenticationFilter,
│       │                                     # OAuth2LoginSuccessHandler, TokenCookieWriter
│       ├── in/websocket/                     # WebSocketAuthHandshakeInterceptor(쿠키 → Principal), StompDestinationGuard(목적지 · 토큰 만료)
│       ├── in/event/UserStatusChangedListener.java   # 탈퇴 · 영구 정지 → 토큰 폐기
│       ├── in/scheduler/ExpiredTokenCleanupScheduler.java
│       ├── out/persistence/
│       └── out/external/                     # jwt/JwtTokenAdapter, crypto/BCryptPasswordHasherAdapter, mail/SmtpMailAdapter
│
├── user/
│   ├── domain/
│   │   ├── model/User.java                   # ACTIVE · SUSPENDED · WITHDRAWN_PENDING · WITHDRAWN 전이, 익명화
│   │   ├── vo/Username.java                  # 영소문자·숫자·.·_ 3~20자
│   │   └── event/                            # UserWithdrawnEvent, UserStatusChangedEvent
│   ├── application/
│   │   ├── port/in/                          # UserCommandUseCase, UserQueryUseCase, UserSettingsUseCase,
│   │   │                                     # UserAccountUseCase(auth), UserStatusUseCase(moderation), UserCounterUseCase(social·feed)
│   │   ├── port/out/                         # UserPersistencePort, UserSettingsPersistencePort, UserQueryPort
│   │   ├── service/
│   │   └── dto/
│   └── adapter/
│       ├── in/web/                           # MeController, UserController, UsernameCheckController, SettingsController
│       ├── in/scheduler/WithdrawalAnonymizeScheduler.java
│       └── out/persistence/
│
├── social/                                   # 2단계: domain 모델 없음
│   ├── application/
│   │   ├── port/in/                          # RelationCommandUseCase(팔로우 · 차단), RelationQueryUseCase(목록 · 관계 판정)
│   │   ├── port/out/RelationPersistencePort.java
│   │   ├── service/
│   │   └── dto/                              # ViewerRelation 계산 결과 등
│   ├── domain/event/UserFollowedEvent.java
│   └── adapter/
│       ├── in/web/                           # FollowController, BlockController
│       └── out/persistence/
│
├── terms/
│   ├── domain/model/Terms.java               # 현재 버전 판정, 필수 여부
│   ├── application/                          # TermsUseCase, TermsPersistencePort
│   └── adapter/in/web/TermsController.java, adapter/out/persistence/
│
├── media/
│   ├── domain/model/MediaFile.java           # PENDING → 업로드 확인 → 처리 완료/실패, 재시도
│   ├── domain/event/MediaUploadedEvent.java
│   ├── application/
│   │   ├── port/in/                          # MediaUploadUseCase, MediaQueryUseCase(다른 모듈: 소유·상태 확인, URL), MediaProcessUseCase
│   │   └── port/out/                         # MediaPersistencePort, ObjectStoragePort, ImageProcessorPort
│   └── adapter/
│       ├── in/web/MediaController.java
│       ├── in/event/MediaUploadedListener.java       # 커밋 후 @Async 처리
│       ├── in/scheduler/                     # MediaRetryScheduler, OrphanMediaCleanupScheduler
│       └── out/external/                     # storage/S3StorageAdapter, image/ImageProcessorAdapter
│
├── place/
│   ├── domain/
│   │   ├── model/                            # Place, BusinessHours, HoursException, PlaceSubmission
│   │   ├── vo/                               # PlaceSourceType, PlaceSubmissionStatus. PlaceCategory · MinuteOfDay는 이후 설계
│   │   └── policy/OpeningHoursPolicy.java    # 특정 일시 영업 여부 (일정 자동 점검 보류 해제 시 사용)
│   ├── application/
│   │   ├── port/in/                          # PlaceQueryUseCase, PlaceSubmissionUseCase
│   │   │                                     # PlaceSearchUseCase(링크 가져오기 매칭, #333). MapPlaceSearchUseCase(#366). PlaceCommandUseCase는 이후 설계
│   │   ├── port/out/                         # PlacePersistencePort, PlaceSubmissionPersistencePort, SubmitterLookupPort, MapPlaceSearchPort(#366)
│   │   ├── service/                          # PlaceQueryService, PlaceSubmissionService, MapPlaceSearchService(#366)
│   │   └── dto/                              # SubmitPlaceCommand, PlaceSubmissionView, SubmitterView
│   └── adapter/
│       ├── in/web/                           # PlaceController, PlaceSubmissionController
│       ├── in/web/admin/AdminPlaceSubmissionController.java
│       ├── out/persistence/                  # 좌표는 JDBC ST_MakePoint. Hibernate Spatial 의존성 없음.
│       │                                     # SubmitterLookupAdapter는 users의 id · public_id · username · display_name만 읽고 user 리포지토리는 쓰지 않음
│       └── out/external/kakao/               # 장소 검색은 우리 DB라 KakaoLocalSearchAdapter는 만들지 않음(#365). 패키지 안내만 있음
│
├── route/                                    # → 5.1
├── savedplace/
│   ├── domain/
│   │   ├── model/SavedPlace.java             # 회원당 장소 1번, 방문 상태, 메모, 출처
│   │   ├── vo/                               # VisitStatus, SavedPlaceSource
│   │   └── event/                            # SavedPlaceDeletingEvent(삭제 직전), SavedPlaceCollectionsChangedEvent(저장 · 수정 직후). 같은 트랜잭션 (6.3)
│   ├── application/
│   │   ├── port/in/                          # SavedPlaceCommandUseCase, SavedPlaceQueryUseCase
│   │   └── port/out/                         # SavedPlacePersistencePort, SavedPlaceQueryPort
│   └── adapter/in/web/                       # SavedPlaceController, UserMapController
│
├── feed/
│   ├── domain/
│   │   ├── model/                            # Feed(+FeedPhoto, FeedPlace), Comment
│   │   ├── policy/FeedVisibilityPolicy.java  # 공개 범위 + 관계 + 삭제 여부 → 볼 수 있는가
│   │   └── event/                            # FeedLikedEvent, CommentCreatedEvent, CommentLikedEvent
│   ├── application/
│   │   ├── port/in/                          # FeedCommandUseCase, FeedQueryUseCase, CommentCommandUseCase,
│   │   │                                     # CommentQueryUseCase, FeedReactionUseCase
│   │   └── port/out/                         # FeedPersistencePort, CommentPersistencePort, ReactionPort(2단계), FeedQueryPort
│   └── adapter/in/web/                       # FeedController, CommentController, ReactionController, UserFeedController
│
├── collection/                               # → 5.2
├── plan/                                     # → 5.1
├── placeimport/                              # → 5.3
├── conversation/                             # → 5.4
│
├── notification/                             # 2단계: domain 모델 없음 (#319)
│   ├── domain/NotificationErrorCode.java · event/NotificationCreatedEvent.java (푸시용, 모듈 안에서만)
│   ├── application/
│   │   ├── dto/                              # NotificationType, NotificationTargetType, NewNotification, NotificationResult · Page,
│   │   │                                     # DevicePlatform, DeviceResult, PushTarget, PushMessage, NewMessagePush
│   │   ├── port/in/                          # NotificationUseCase(목록 · 안 읽은 수 · 읽음 · 생성 · 탈퇴 정리),
│   │   │                                     # DeviceUseCase(내 기기), PushUseCase(푸시 발송, 리스너용)
│   │   ├── port/out/                         # NotificationPersistencePort, NotificationQueryPort, NotificationPushPort,
│   │   │                                     # DevicePersistencePort, PushTargetQueryPort, PushSenderPort
│   │   └── service/                          # NotificationService, DeviceService, PushService, PushTexts(푸시 문구)
│   └── adapter/
│       ├── in/web/                           # NotificationController, DeviceController(/me/devices)
│       ├── in/event/                         # SocialNotificationListener, FeedNotificationListener, AfterCommitNotifier,
│       │                                     # NotificationWithdrawalListener, PushListener(커밋 후 → 푸시 스레드)
│       │                                     # (후속: Collection · Creator 리스너)
│       ├── out/persistence/                  # NotificationPersistenceAdapter, DevicePersistenceAdapter,
│       │                                     # query/NotificationQueryAdapter · PushTargetQueryAdapter
│       ├── out/websocket/StompNotificationPushAdapter.java
│       └── out/external/fcm/                 # FcmConfig(키가 있으면 FCM), FcmPushSender, LoggingPushSender
│
├── moderation/                               # 회원 접수·신고 처리·사용자 조회·제재·해제 구현
│   ├── domain/
│   │   ├── ModerationErrorCode.java · ReportRules.java · ReportContentComparison.java
│   │   ├── model/                            # Report, ReportSnapshot(FULL · imageUrl null), Sanction
│   │   └── vo/                               # ReportTargetType, ReportStatus, ReportAction, ReportReason, SanctionType
│   ├── application/
│   │   ├── ReportSnapshots.java              # 조회 결과 → 전체 본문 스냅샷. 회원·컬렉션은 거절
│   │   ├── port/in/                          # ReportUseCase, ReportAdminUseCase, SanctionUseCase, UserAdminQueryUseCase
│   │   ├── port/out/                         # ReportPersistencePort(접수·조회·잠금·처리), SanctionPersistencePort, AdminUserQueryPort,
│   │   │                                     # ReportSnapshotWriter, ReportTargetLookupPort,
│   │   │                                     # ReportTargetPreviewPort, ReportPartyLookupPort
│   │   ├── service/                          # ReportService, ReportAdminService, SanctionService, UserAdminQueryService
│   │   └── dto/                              # ReportCommand, ReportReceipt, ReportTargetLookup, ReportView
│   └── adapter/
│       ├── in/web/ReportController.java      # POST /reports. request/CreateReportRequest, response/CreateReportResponse
│       ├── in/web/admin/AdminReportController.java · AdminUserController.java
│       └── out/
│           ├── persistence/                  # ReportPersistenceAdapter, ReportJpaEntity, ReportJpaRepository
│           │   └── query/                    # ReportTargetLookupAdapter · ReportTargetPreviewAdapter (JDBC)
│           └── snapshot/ReportSnapshotJsonAdapter.java   # text · imageUrl null · reportedUserId · textScope
│
├── creator/
│   ├── domain/
│   │   ├── model/                            # Creator(신청 · 승인 · 거절 · 박탈, 재신청), CreatorGrade, PayoutAccount
│   │   ├── vo/FeeRate.java                   # 0.30~0.35, 금액 × 수수료율 계산
│   │   └── event/                            # CreatorApprovedEvent, CreatorRejectedEvent, CreatorSuspendedEvent
│   ├── application/
│   │   ├── port/in/                          # CreatorUseCase, CreatorReviewUseCase(admin), PayoutAccountUseCase,
│   │   │                                     # SellerQueryUseCase(collection: 판매 가능 여부 · 수수료율)
│   │   └── port/out/                         # CreatorPersistencePort, PayoutAccountPersistencePort, EncryptionPort
│   └── adapter/
│       ├── in/web/CreatorController.java
│       ├── in/web/admin/AdminCreatorController.java
│       ├── in/scheduler/ResidentNumberPurgeScheduler.java
│       └── out/external/crypto/AesGcmEncryptionAdapter.java
│
├── settlement/                               # → 5.2
├── payment/                                  # → 5.2
│
└── admin/
    ├── domain/model/Admin.java               # SUPER_ADMIN · OPERATOR · STAFF, ACTIVE · DISABLED · DELETED
    ├── application/
    │   ├── dto/AdminAccount.java
    │   ├── port/in/                          # AdminActionLogUseCase · AdminSessionUseCase · AdminPlaceWriteAccessUseCase
    │   ├── port/out/                         # AdminActionLogPersistencePort · AdminAccountPort
    │   └── service/                          # 관리자 세션·쓰기 권한·활성 계정 확인
    └── adapter/
        ├── in/web/AdminSessionController.java
        └── out/persistence/AdminAccessVerifierAdapter.java # AdminAccountPort 구현

backend/src/main/resources/
├── application.yml · application-local.yml · application-prod.yml
├── db/migration/                             # V1__init_schema.sql … (PostgreSQL 문법)
└── prompts/place-import/                     # v1.md … (파일 이름 = prompt_version)
```

### 4.5 `common`에 넣는 것과 넣지 않는 것

| 넣음 | 넣지 않음 |
| --- | --- |
| 오류 응답 형식, `BusinessException`, `ErrorCode` 인터페이스 | 모듈별 오류 코드 (각 모듈 `<Module>ErrorCode`) |
| 커서 페이지, `@CurrentUser`, 인증 주체 타입(`LoginUser`, `AdminPrincipal`) | 토큰 발급·검증 구현 (`auth`) |
| JPA 공통 설정, 생성·수정 시각, PostGIS 변환 | 특정 테이블 쿼리 |
| WebSocket 브로커 설정 · 서버 간 전달(Redis Pub/Sub), Async Executor, Clock | 업무 스케줄, 어떤 이벤트를 누구에게 보낼지 (각 모듈의 Push 어댑터) |
| **공유 커널** (아래 5개만) | 가격 규칙, 수수료 계산, 공개 범위 외의 권한 규칙, `StringUtils` 같은 잡동사니 |

**공유 커널(`common/domain`)** — 모든 모듈이 같은 의미로 쓰고, 바뀌면 어차피 모든 모듈을 고쳐야 하는 값만 둡니다.

| 타입 | 내용 | 둔 이유 |
| --- | --- | --- |
| `Visibility` | `PUBLIC` · `FOLLOWERS` · `PRIVATE` + `allows(ViewerRelation)` | 게시물 · 컬렉션 · 장소 · 설정이 같은 3단계 규칙을 씁니다 (프론트도 `shared/config/visibility.ts`) |
| `ViewerRelation` | `OWNER` · `FOLLOWER` · `OTHER` · `ANONYMOUS` | `Visibility.allows`의 입력. 값은 `social`이 계산해서 넘깁니다 |
| `GeoPoint` | 위도·경도 + 범위 검증 | `place`, `route`, `plan`, `placeimport`가 좌표를 주고받습니다 |
| `BoundingBox` | `서,남,동,북` | 지도 범위 조회 (`place`, `savedplace`, `feed`) |
| `HangulQueryPolicy` | 검색어의 한글 입력 상태 처리: 겹자음 풀기(`ㅄ` → `ㅂㅅ`), 입력 도중 마지막 받침 옮기기(`블룹` → `블루ㅂ`) | 장소 이름 검색(`place`)과 컬렉션 제목 검색(`collection`)이 같은 두벌식 입력 규칙을 씁니다(#410). 순수 함수 |

공유 커널에 타입을 추가하려면 PR에 "두 개 이상의 모듈이 **같은 규칙**으로 쓴다"는 근거를 적고 모든 모듈 담당자의 리뷰를 받습니다.

---

## 5. 핵심 영역 상세 설계

### 5.1 Plan + Route + Place

> **현재 구현(#342)은 이 설계보다 단순합니다.** 일정 편집을 '순서 + 시간이 정해진 곳만 고정 시간'으로 줄여(프론트 9.3), `Plan` · `PlanItem`과 상태 · 방문 기록 규칙만 만들었습니다. 예약(`Reservation`), 시간표 · 충돌 검증(`ItineraryTimeline` · `ScheduleConflictChecker`), 날씨는 없습니다. 지금 API와 규칙은 3장 plan 표와 common 5.19를 봅니다. 아래는 그 기능들을 다시 넣을 때의 설계입니다.
>
> **동선 추천(#395)은 이 설계대로 들어갔습니다.** `VisitOrderOptimizer`는 체류 시간 없이 이동 시간 합만 줄이고, 1번 장소는 옮기지 않습니다(출발점이 따로 없어서, 바꾸려면 그 장소를 맨 위로 옮김).
> **실제 도보 시간(#405):** 길찾기는 도보 하나(카카오맵 도보 경로 조회)라 `DirectionsPort` 대신 `WalkingRoutePort`, `TravelTimeCachePort` 대신 `TravelLegCachePort`(경로 좌표까지 캐시)입니다. 2km 넘는 쌍은 대중교통을 가정한 어림값을 그대로 씁니다. `TravelMode` · `GET /travel-times`는 없습니다. 자세한 규칙은 3장 route입니다.
> 한 번 계산의 호출 상한(60쌍)을 넘는 일정(약 12곳 넘음)은 쌍 순서(i < j)로 뒤쪽이 어림값이라, 실제 시간과 어림값이 섞인 표로 순서를 정합니다. 실제 도보가 어림보다 대체로 길면 어림 쌍 쪽으로 치우칠 수 있어 `estimated: true`로 알립니다. 회원별 하루 제한(#416)을 다 써도 같은 방식으로 섞입니다.

#### 5.1.1 책임 분리

```
plan (일정 규칙)                     route (이동 시간)                 place (장소)
─────────────────────               ────────────────────             ─────────────
Plan · PlanItem · Reservation        TravelTimeQueryUseCase           PlaceQueryUseCase
VisitOrderOptimizer   ◀─ 행렬 ──    TravelTimeMatrix 계산             좌표 · 영업시간
ScheduleConflictChecker              DirectionsPort ──▶ 외부 길찾기
ItineraryTimeline                    TravelTimeCachePort
WeatherPort ──▶ 외부 날씨
```

| 질문 | 답 |
| --- | --- |
| 최적화 알고리즘은 어디에? | `plan/domain/policy/VisitOrderOptimizer`. 입력은 **정점 목록 + 이동 시간 표**, 출력은 순서. 외부 API · DB를 전혀 모르는 순수 함수라서 표를 직접 만들어 단위 테스트합니다 |
| 외부 길찾기 호출은 어디에? | `route/adapter/out/external/directions/`. `route`는 장소 쌍마다 이동 시간을 구해 **표(행렬)** 로 돌려줄 뿐, 순서를 정하지 않습니다 |
| 둘은 어떻게 만나나? | `plan/application/service/PlanRouteService`가 ① 일정 조회 → ② `PlaceQueryUseCase`로 좌표 조회 → ③ `TravelTimeQueryUseCase.matrix(points, mode)` → ④ 결과를 plan의 `TravelTimeTable`(VO)로 변환 → ⑤ 도메인 정책 호출 |
| 왜 `route` 결과를 plan VO로 바꾸나? | plan의 domain이 route의 타입을 import하면 모듈 경계가 domain까지 들어옵니다. 변환은 service의 몇 줄이고, 그 대가로 길찾기 응답이 바뀌어도 최적화 코드는 그대로입니다 |
| 길찾기 제공자가 바뀌면? | `route/adapter/out/external/directions/` 안만 바뀝니다. plan은 수정하지 않습니다 |
| 외부 API가 실패하면? | `route`가 직선거리 기반 추정치(`StraightLineEstimator`)로 채우고 `estimated = true`를 붙여 돌려줍니다. plan은 결과 화면에 "추정치"를 표시할 수 있습니다 |

#### 5.1.2 `plan` 상세 트리

```
plan/
├── domain/
│   ├── PlanErrorCode.java
│   ├── model/
│   │   ├── Plan.java                       # 애그리거트 루트. 소유자, 날짜, 상태(PLANNING → UPCOMING → DONE, DONE도 수정 가능)
│   │   │                                   # addItem · removeItem · reorder(전체 id 목록을 받아 0..n-1로 재배치) · complete
│   │   ├── PlanItem.java                   # 순서, 고정 시간, 방문 여부·시각, 일정 외 방문(is_extra). 같은 일정에 같은 장소 1번
│   │   └── Reservation.java                # PlanItem당 0..1. 시작·종료 시각, 인원, 예약 번호
│   ├── vo/
│   │   ├── PlanStatus.java
│   │   ├── TimeAnchor.java                 # "이 장소는 HH:mm에 도착해야 함" (고정 시간 또는 예약 시작)
│   │   ├── StayDuration.java               # 체류 시간 (값 출처 미정, 8.1 #2)
│   │   └── TravelTimeTable.java            # 장소 쌍 → 분 · 추정 여부. route 결과를 plan의 말로 바꾼 것
│   └── policy/
│       ├── ItineraryTimeline.java          # 순서 + 표 + 체류 시간 + 고정 시간 → 장소별 도착·출발 시각
│       ├── ScheduleConflictChecker.java    # 고정 시간 순서 역전, 고정 시간 사이 이동·체류 시간 부족 → 경고 목록(막지 않음)
│       └── VisitOrderOptimizer.java        # 이동 시간 합 최소화. 고정 시간이 있는 장소는 시간 순서 유지
├── application/
│   ├── port/
│   │   ├── in/
│   │   │   ├── PlanCommandUseCase.java     # 일정 생성·수정·삭제, 장소 추가·수정·삭제·순서 변경, 예약, 방문
│   │   │   ├── PlanQueryUseCase.java       # 내 목록, 상세, 사용자 공개 일정, 날씨
│   │   │   └── PlanRouteUseCase.java       # 경로 미리보기, 순서 최적화 추천 (외부 호출이 있어 분리)
│   │   └── out/
│   │       ├── PlanPersistencePort.java    # Plan 애그리거트 전체(items · reservations) 조회·저장·삭제, 소유자 확인용 조회
│   │       ├── PlanQueryPort.java          # 목록 · 상세 화면 (장소 이름·사진 JOIN)
│   │       └── WeatherPort.java            # 날짜 + 좌표 → 예보
│   ├── service/
│   │   ├── PlanCommandService.java         # 방문 처리 시 SavedPlaceCommandUseCase.markVisited 호출 (같은 트랜잭션)
│   │   ├── PlanQueryService.java
│   │   └── PlanRouteService.java           # 5.1.1의 ①~⑤. DB에 쓰지 않음 → 트랜잭션 readOnly, 외부 호출은 트랜잭션 밖
│   └── dto/
│       ├── CreatePlanCommand.java · UpdatePlanCommand.java · PlanItemCommand.java · ReorderCommand.java · ReservationCommand.java
│       └── PlanDetailResult.java · PlanSummaryResult.java · RoutePreviewResult.java · RouteSuggestionResult.java · WeatherResult.java
└── adapter/
    ├── in/web/
    │   ├── PlanController.java             # /plans, /plans/{planId}, /weather
    │   ├── PlanItemController.java         # /items/**, /reservation, /visit
    │   ├── PlanRouteController.java        # GET /route-suggestion (#395). 이전 설계의 /route-preview는 만들지 않음
    │   ├── UserPlanController.java         # /users/{username}/plans
    │   ├── request/ · response/
    ├── out/persistence/
    │   ├── PlanPersistenceAdapter.java · PlanQueryAdapter.java
    │   ├── entity/                         # PlanJpaEntity, PlanItemJpaEntity, PlanItemReservationJpaEntity
    │   ├── repository/
    │   └── mapper/PlanMapper.java          # 자식 2단계 애그리거트라 별도 Mapper
    └── out/external/weather/WeatherApiAdapter.java   # 제공자 미정. 응답 DTO는 이 패키지 밖으로 나가지 않음
```

**왜 이 계층인가**
- `Plan.reorder()`가 도메인에 있는 이유: "모든 항목이 정확히 한 번씩 포함", "0부터 연속 번호" 같은 불변식은 화면·API가 바뀌어도 같아야 합니다.
- `ScheduleConflictChecker`가 policy인 이유: 일정(Plan)만으로 판정할 수 없고 이동 시간 표라는 **외부에서 온 값**이 필요합니다. 모델 메서드로 두면 Plan이 이동 시간을 필드로 가져야 합니다.
- `PlanRouteUseCase`를 분리한 이유: 외부 호출이 있는 유일한 기능이라 실패·지연·비용 특성이 다릅니다. 테스트에서 이 서비스만 Fake `TravelTimeQueryUseCase`가 필요합니다.
- 최적화 결과를 저장하지 않는 이유: 명세서상 "추천"입니다. 사용자가 받아들이면 프론트가 장소 목록 저장(`PUT /plans/{planId}`)으로 저장합니다. 그래서 `GET /route-suggestion`은 DB를 바꾸지 않고 여러 번 호출해도 같습니다.

#### 5.1.3 고정 · 유동 장소와 충돌 검증

| 개념 | 판정 |
| --- | --- |
| 고정 장소 | `fixed_time`이 있음. 없고 예약 `start_time`이 있으면 그 값 (둘 중 무엇이 우선인지 미정, 8.5 #2) |
| 유동 장소 | 고정 시간이 없음. 최적화 때 위치가 바뀔 수 있음 |
| 출발 시각 | 고정 장소: `max(도착, 고정 시각) + 체류`, 예약 `end_time`이 있으면 그 시각 |

`plans`에 하루 시작 시각 컬럼이 없으므로, 검증은 **고정 장소를 기준점으로 구간을 나눠** 합니다.

```
[유동 A] → [고정 B 12:00] → [유동 C] → [유동 D] → [고정 E 15:00]
            └──────── 구간: B 출발 ~ E 도착 ────────┘
필요 시간 = 이동(B→C) + 체류(C) + 이동(C→D) + 체류(D) + 이동(D→E)
필요 시간 > (15:00 − B 출발)  →  경고 NOT_ENOUGH_TIME
```

| 경고 | 조건 |
| --- | --- |
| `FIXED_TIME_ORDER` | 목록 순서상 뒤에 있는 고정 장소가 시간은 더 이름 |
| `NOT_ENOUGH_TIME` | 두 고정 장소 사이 필요 시간이 간격보다 김 |
| `ESTIMATED_TRAVEL_TIME` | 이동 시간 일부가 추정치 |
| `STAY_TIME_UNKNOWN` | 체류 시간을 알 수 없어 0으로 계산함 (8.1 #2가 정해질 때까지) |

경고는 저장·변경을 **막지 않습니다** (프론트 9.3의 "막지 않고 안내만"과 같은 원칙). 영업시간 충돌은 일정 자동 점검 보류(common 부록 A.7)에 포함되므로 지금은 넣지 않고, 보류를 풀면 `PlaceQueryUseCase`가 `OpeningHoursPolicy` 결과를 제공합니다.

#### 5.1.4 순서 최적화 알고리즘

| 장소 수 | 방법 | 이유 |
| --- | --- | --- |
| ≤ 12 (1번 장소를 뺀 장소 수) | 고정 장소 순서를 지키며 비트마스크 DP(Held-Karp)로 완전 탐색 | 하루 일정은 대부분 이 범위. 결과가 항상 최적이라 설명하기 쉬움. 2^12 × 12 × 12 ≈ 59만 번 |
| > 12 (일정은 30곳까지) | 최근접 이웃으로 시작 → 2-opt(구간 뒤집기) · 한 곳 옮기기로 개선, 고정 장소 순서 제약 유지 | 계산량 제한 |

- 입력 장소 수 상한과 외부 API 호출 수 상한(장소 n개면 n×(n−1)쌍)을 설정값으로 둡니다. 상한을 넘으면 `route`가 직선거리 추정치로 채웁니다.
- 결과에는 순서와 함께 **이전 대비 이동 시간 차이**, 남은 경고를 돌려줍니다.

#### 5.1.5 `route` 상세 트리

```
route/
├── domain/
│   ├── vo/
│   │   ├── TravelMode.java                 # 명세서 mode 값 (값 목록 미정, 8.7)
│   │   ├── TravelLeg.java                  # 분 · 미터 · 추정 여부
│   │   └── TravelMatrix.java               # 정점 n개의 n×n TravelLeg
│   └── policy/StraightLineEstimator.java   # 하버사인 거리 ÷ 수단별 평균 속도 (외부 실패·상한 초과 시)
├── application/
│   ├── port/in/TravelTimeQueryUseCase.java # between(placeA, placeB, mode) — API용
│   │                                       # matrix(List<GeoPoint>, mode) — plan용
│   ├── port/out/
│   │   ├── DirectionsPort.java             # 외부 길찾기 (구간 또는 행렬). 행렬 API가 없는 제공자면 어댑터가 구간 호출을 묶음
│   │   └── TravelTimeCachePort.java        # (출발, 도착, 수단) → TravelLeg
│   ├── service/TravelTimeQueryService.java # 캐시 → 외부 → 실패 시 추정치. 트랜잭션 없음
│   └── dto/TravelTimeResult.java · TravelMatrixResult.java
└── adapter/
    ├── in/web/TravelTimeController.java    # GET /travel-times
    └── out/external/
        ├── directions/DirectionsApiAdapter.java    # 제공자 확정 후 이름 변경. 수단마다 제공자가 다르면 그때 수단별 어댑터 + 선택 로직
        └── cache/InMemoryTravelTimeCacheAdapter.java   # Caffeine. 서버가 여러 대가 되면 공유 캐시로 교체
```

`route`는 테이블이 없으므로 `persistence`가 없습니다. 장소 id로 받는 API(`/travel-times`)를 위해 `place`의 `PlaceQueryUseCase`만 호출합니다.

---

### 5.2 Collection + Payment + Settlement

#### 5.2.1 모듈 협력 방식

결제 준비·승인·복구, 구매 권한과 최초 열람, 회원·관리자 환불, 월 마감과 외부 취소에 따른 정산 기록을 다룹니다. 구매·환불 알림은 후속입니다.

```
          ┌─────────────────────── collection ───────────────────────┐
          │  CollectionPaymentHandler (adapter/in/payment)            │
          │      implements payment.PaymentPurposeHandler   ◀────────┼──── payment가 호출 (SPI)
          │  PurchaseRefundService ─────────────────────────────────┼──▶ payment.RefundRecordUseCase
          │  SellerQueryUseCase 호출 ───────────────────────────────┼──▶ creator
          └───────────────────────────────────────────────────────────┘
settlement ──▶ collection.PurchaseSettlementUseCase
collection ──▶ LinkedPurchaseRefunded (동기 이벤트) ──▶ settlement
```

| 협력 | 방식 | 이벤트로 하지 않는 이유 |
| --- | --- | --- |
| 결제 준비 시 금액 · 대상 확인 | payment → `PaymentPurposeHandler.prepare` (SPI, 동기) | 결과(금액)가 지금 필요 |
| 승인 후 구매 권한 부여 | payment → `PaymentPurposeHandler.onApproved` (SPI, **같은 트랜잭션**) | 결제 APPROVED와 구매 생성은 함께 성공하거나 함께 실패해야 함. 이벤트는 커밋 후 유실 가능 |
| 환불 신청 | collection → `RefundRecordUseCase.recordRequest` (동기) | 자격 재검증과 신청 저장을 한 트랜잭션에서 처리 |
| 환불 완료 후 구매 회수 | payment → `PaymentPurposeHandler.onRefunded` (SPI, 같은 트랜잭션) | 위와 같음 |
| 정산 연결 구매의 권한 회수 | `LinkedPurchaseRefunded` → settlement (동기, 같은 트랜잭션) | 구매 회수와 보류·조정 기록이 함께 성공해야 함 |
| 크리에이터 박탈 시 판매 처리 | 이벤트 대신 DB 트리거 `collection_pause_unapproved_creator` · `collection_pause_inactive_member` (8.5 #5) | creator가 collection을 부르면 순환하므로 상태 변경과 같은 트랜잭션에서 DB가 판매를 멈춤 |

**SPI(`PaymentPurposeHandler`)로 순환을 끊는 방법:** 인터페이스는 `payment/application/port/out`에 있고(payment가 "결제 목적별 처리"를 바깥에 요구), 구현은 `collection/adapter/in/payment`에 있습니다. 결제 승인과 전액 취소의 권한 변경은 SPI로 위임합니다. 관리자 환불은 구매 자격·잠금에 `PurchaseRefundUseCase`를 사용합니다. 정산 모듈은 `PurchaseSettlementUseCase`와 구매 회수 이벤트를 사용합니다.

#### 5.2.2 `collection` 상세 트리

```
collection/
├── domain/
│   ├── CollectionErrorCode.java
│   ├── model/
│   │   ├── Collection.java                 # 애그리거트 루트: 제목·설명·공개 범위·핀·노출·표지·가격 + 구성 장소 목록
│   │   │                                   # changePrice(price, sellerEligible) · addPlace · removePlace · reorder · contentFingerprint()
│   │   ├── CollectionPlace.java            # 저장 장소 id, 장소 id, 순서 (앞 2곳 = 미리보기)
│   │   ├── CollectionVersion.java          # 별도 애그리거트. 버전 번호, 제목·설명·장소 수, 장소 목록(이름 포함) — 추가만
│   │   └── CollectionPurchase.java         # 별도 애그리거트. 금액·수수료율·수수료, ACTIVE/REFUNDED, 첫 열람, 버전, 결제, 정산
│   │                                       # 최초 열람·권한 회수. 정산 번호 연결은 포트에서 조건부 UPDATE
│   ├── vo/
│   │   ├── CollectionPrice.java            # null(무료) 또는 500~50,000 · 100원 단위
│   │   ├── PurchaseStatus.java
│   │   └── PinColor.java                # LIME · GREEN · BROWN (DB collections.pin_color, 기본 GREEN)
│   ├── policy/
│   │   ├── CollectionAccessPolicy.java     # (공개 범위 허용?, 가격, 소유자?, 구매 상태) → FULL / PREVIEW(앞 2곳) / NONE
│   │   ├── RefundWindowPolicy.java         # 환불 가능 = ACTIVE · 첫 열람 전 · 168시간 미만 · 정산 전
│   │   │                                   # 환불과 정산이 같은 기준을 써야 하므로 한 클래스에 둠
│   │   └── VersionSnapshotPolicy.java      # 최신 버전과 현재 내용(fingerprint)이 다르면 새 버전 필요
├── application/
│   ├── dto/LinkedPurchaseRefunded.java     # 정산 연결 구매 회수
│   ├── port/
│   │   ├── in/
│   │   │   ├── CollectionCommandUseCase.java    # 생성·수정·삭제, 장소 추가·수정·제거·순서
│   │   │   ├── CollectionQueryUseCase.java      # 내 목록, 상세(권한별), 탐색, 사용자 공개 목록
│   │   │   ├── CollectionVersionQueryUseCase.java # 판매 버전 목록·상세 (소유자 전용, #290 · #291)
│   │   │   ├── PurchaseQueryUseCase.java        # 내 구매 목록·상세, 스냅샷 열람(첫 열람 기록)
│   │   │   ├── PurchaseRefundUseCase.java       # 환불 신청
│   │   │   ├── PurchaseGrantUseCase.java        # 결제 SPI 어댑터 전용: 구매 가능 확인 · 권한 부여 · 회수
│   │   │   └── PurchaseSettlementUseCase.java   # settlement 전용: 정산 대상 조회 · 정산 연결
│   │   └── out/
│   │       ├── CollectionPersistencePort.java   # Collection + CollectionPlace
│   │       ├── CollectionVersionPersistencePort.java
│   │       ├── PurchasePersistencePort.java     # 본인·결제 기준 잠금, 최초 열람 저장, 정산 후보 잠금·연결
│   │       └── CollectionQueryPort.java         # 상세·탐색·목록 (잠금 반영, savedByMe JOIN)
│   ├── service/
│   │   ├── CollectionCommandService.java        # 가격 설정 시 SellerQueryUseCase로 판매 자격 확인
│   │   ├── CollectionQueryService.java          # RelationQueryUseCase → ViewerRelation → CollectionAccessPolicy
│   │   ├── PurchaseQueryService.java
│   │   ├── PurchaseRefundService.java
│   │   ├── PurchaseGrantService.java            # 5.2.4 tx2 안에서 실행
│   │   └── PurchaseSettlementService.java
│   └── dto/
│       ├── CreateCollectionCommand.java · UpdateCollectionCommand.java · CollectionItemCommand.java …
│       ├── PurchaseGrantCommand.java · RefundRequestCommand.java
│       └── CollectionDetailResult.java (accessLevel, lockedPlaceCount 포함) · PurchaseResult.java · PurchaseSnapshotResult.java · SettleablePurchaseResult.java
└── adapter/
    ├── in/web/
    │   ├── CollectionController.java · CollectionItemController.java · UserCollectionController.java
    │   ├── PurchaseController.java          # /me/purchases/**
    │   ├── (후속 설계) RefundController.java # POST /purchases/{purchaseId}/refunds
    │   ├── request/ · response/
    ├── in/payment/CollectionPaymentHandler.java    # PaymentPurposeHandler 구현 → PurchaseGrantUseCase 호출만
    ├── in/event/
    │   ├── SavedPlaceDeletingListener.java  # 같은 트랜잭션: 구성 장소 제거 · place_count 갱신
    │   ├── CollectionWithdrawalListener.java  # 같은 트랜잭션: 탈퇴 회원 컬렉션 소프트 삭제 · 판매 중지 (#357)
    │   ├── SavedPlaceCollectionsChangedListener.java  # 같은 트랜잭션: 저장하면서 고른 컬렉션에 담기 · 빼기 (8.1 #13)
    │   └── CreatorSuspendedListener.java    # 정책 확정 후 구현
    └── out/persistence/
        ├── entity/                          # CollectionJpaEntity, CollectionPlaceJpaEntity, CollectionVersionJpaEntity,
        │                                    # CollectionVersionPlaceJpaEntity, CollectionPurchaseJpaEntity
        ├── repository/ · mapper/CollectionMapper.java · mapper/CollectionVersionMapper.java
        ├── *PersistenceAdapter.java
        └── query/CollectionQueryAdapter.java     # places를 JOIN하는 조회 SQL (6.1)
```

**왜 이 계층인가**
- `CollectionPurchase`를 Collection과 **다른 애그리거트**로 둔 이유: 구매는 수천 건이 될 수 있고, 구매 하나를 만들 때 컬렉션 전체를 잠그면 안 됩니다. 컬렉션 id로만 참조합니다.
- `RefundWindowPolicy`가 collection에 있는 이유: 환불 가능 기준과 정산 포함 기준은 **같은 조건의 반대**입니다. 한쪽만 바뀌면 "환불됐는데 정산도 된" 구매가 생깁니다. settlement는 이 판정을 `PurchaseSettlementUseCase`로 받기만 합니다.
- `CollectionPaymentHandler`가 `adapter/in`인 이유: payment 모듈이 **호출해 들어오는** 입구라서 HTTP 컨트롤러와 같은 위치입니다. 변환만 하고 규칙은 `PurchaseGrantService`에 있습니다.

#### 5.2.3 `payment` 상세 트리

```
payment/
├── domain/
│   ├── PaymentErrorCode.java
│   ├── model/
│   │   ├── Payment.java                    # READY → APPROVING → APPROVED | FAILED
│   │   │                                   # approving(key, now) · approved(…) · failed(…) · note(…)
│   │   └── Refund.java                     # REQUESTED · PROCESSING · CANCEL_UNKNOWN · REJECTED · COMPLETED
│   └── vo/
│       └── PaymentStatus.java · PaymentPurpose.java · RefundStatus.java
├── application/
│   ├── port/
│   │   ├── in/
│   │   │   ├── PaymentUseCase.java         # prepare, confirm
│   │   │   ├── RefundRecordUseCase.java    # 회원 신청·상태 조회
│   │   │   ├── AdminRefundUseCase.java · RefundRecoveryUseCase.java
│   │   │   ├── PaymentQueryUseCase.java    # 내 결제 내역
│   │   │   └── PaymentRecoveryUseCase.java # 스케줄러 · 웹훅의 결제 복구
│   │   └── out/
│   │       ├── PaymentPersistencePort.java # findByOrderIdForUpdate, save
│   │       ├── RefundPersistencePort.java
│   │       ├── PaymentGatewayPort.java     # approve / cancel / inquire. 결과는 성공 · 거절 · 알 수 없음(타임아웃) 세 가지
│   │       └── PaymentPurposeHandler.java  # SPI: purpose(), prepare(userId, targetId) → 금액·주문명,
│   │                                       #      onApproved(PaidOrder), onRefunded(paymentId)
│   ├── service/
│   │   ├── PaymentService.java             # confirm은 트랜잭션 없이 아래 단계를 순서대로 호출
│   │   ├── PaymentApprovalSteps.java       # @Transactional 단계 메서드: begin(tx1), complete(tx2), markFailed
│   │   │                                   # 별도 빈인 이유: 같은 클래스 안 호출은 Spring 트랜잭션 프록시를 거치지 않음
│   │   ├── RefundRecordService.java · AdminRefundService.java · RefundProcessingSteps.java
│   │   ├── PaymentQueryService.java
│   │   ├── PaymentCompensationService.java # confirm · 복구 공통 보상
│   │   └── PaymentReconciliationService.java
│   └── dto/
│       └── ApprovalStart.java · PaymentResult.java
└── adapter/
    ├── in/web/PaymentController.java       # /payments/prepare, /payments/confirm, /me/payments (+ request/ · response/)
    ├── in/web/admin/AdminRefundController.java
    ├── in/web/TossWebhookController.java · TossWebhookVerifier.java
    ├── in/scheduler/PaymentRecoveryScheduler.java    # 오래된 승인·환불을 별도 배치로 조회
    ├── out/persistence/
    └── out/external/pg/
        ├── TossPaymentGatewayAdapter.java  # 승인·조회·보상 전액 취소
        └── UnconfiguredPaymentGatewayAdapter.java # 서버 키 누락 시 승인 거절
```

> **구현 상태 (#440):** `PaymentController`, `TossWebhookController`, `PaymentRecoveryScheduler`를 통해 결제 준비·승인·조회, 웹훅, 복구를 처리합니다. `TossPaymentGatewayAdapter`는 토스페이먼츠 코어 API에 직접 연결합니다. HTTP 계약은 [common 5.22](common_blueprint.md#522-유료-컬렉션-판매와-결제-및-구매), 화면과 rewrite는 [frontend 8.6](frontend_blueprint.md#86-mock--실제-api-전환)을 따릅니다.

#### 5.2.4 결제 승인과 구매 권한 확정 (정합성)

PG 조회·승인·취소는 **DB 트랜잭션과 행 잠금 밖**에서 호출합니다.

```
POST /payments/prepare { purpose, targetId }
  tx: 공개 UUID 조회 → 컬렉션 구매 자격 검사 → 서버 가격·주문명 결정
      내부 target_id, 서버 생성 orderId, amount, READY 저장

POST /payments/confirm { orderId, paymentKey, amount }
  tx1: SELECT … FOR UPDATE (order_id) → 본인 확인
       APPROVED → 기존 구매 ID 반환 / APPROVING → 409 PAYMENT_IN_PROGRESS
       READY → 저장 금액과 현재 가격 검사 → payment_key 저장, APPROVING 커밋
  PG 승인: 거절 → FAILED / 결과 미확정 → APPROVING
  tx2: 일치하는 PG 승인 결과 → APPROVED 저장 + 스냅샷 확정·구매 권한 생성
       권한 생성 실패 → tx2 전체 롤백 → 별도 보상 경로
```

| 항목 | 현재 동작 |
| --- | --- |
| 응답 검증 | confirm 성공 및 PG 조회 결과의 주문번호·결제 키·금액을 저장값과 비교합니다. 일치하는 `DONE`과 승인 시각으로 완료합니다. confirm 성공 응답의 식별 정보가 다르면 기존 정책에 따라 요청 주문의 보상을 시도하고, 조회가 불일치하면 기록만 남깁니다. PG 응답 원문은 `pg_raw_response`에 적재하지 않습니다. |
| 구매 자격 | `CollectionPaymentHandler`는 결제 SPI를 구현하고 `PurchaseGrantUseCase`에 위임합니다. `PurchaseGrantService`에서 영속성 out-port, 구매자·판매자 상태, 판매 자격·수수료율, 소유자·공개·판매 상태, 기존 활성 구매를 처리합니다. |
| 잠금과 재검증 | 준비의 공개 UUID 행 조회 잠금을 유지합니다. 공통 검사에서는 구매자·판매자를 ID 오름차순으로 잠근 뒤 컬렉션 행을 잠급니다. confirm 시작에서 바뀐 가격은 `PAYMENT_PRICE_CHANGED`로 거절합니다. 권한 부여 때 판매 자격을 다시 확인하고 결제 금액을 현재 가격과 대조한 뒤 버전과 당시 수수료율을 확정합니다. |
| 중복 처리 | `payments.order_id`와 `collection_purchases.payment_id`의 UNIQUE 및 활성 구매 부분 UNIQUE가 적용됩니다. 같은 결제 권한은 재사용합니다. 승인 완료와 보상 시작은 같은 결제 행 잠금을 사용합니다. |

##### 토스페이먼츠 직접 연동

| 항목 | 현재 동작 |
| --- | --- |
| 카드 결제창 | 프론트는 `NEXT_PUBLIC_TOSS_CLIENT_KEY`의 `test_ck` 계열만 SDK로 엽니다. `live_ck`를 사용하는 운영 결제창은 현재 프론트에서 열리지 않습니다. |
| 서버 인증 | `TOSS_SECRET_KEY`는 비운영 프로필에서 `test_sk`, `prod`에서 `live_sk` 계열만 허용합니다. 누락 시 `UnconfiguredPaymentGatewayAdapter`로 승인 거절 처리합니다. 서버 키와 `TOSS_WEBHOOK_SECURITY_KEY`는 서버 환경에만 둡니다. |
| 승인·조회·취소 | 승인 `POST /v1/payments/confirm`, 조회 `GET /v1/payments/{paymentKey}` 또는 `GET /v1/payments/orders/{orderId}`, 보상 전액 취소 `POST /v1/payments/{paymentKey}/cancel`. POST 멱등 키는 승인 `approve-{orderId}`, 보상 `compensate-{orderId}`, 회원 환불 `refund-{refundId}`입니다. 각 재시도는 같은 키와 취소 사유를 사용합니다. 토스의 멱등 키 유효 기간은 15일입니다. |
| 웹훅 | `POST /api/v1/payments/toss/webhook`은 원문과 전송 시각의 HMAC-SHA256 서명 및 시각 오차 5분 이내를 검증합니다. `PAYMENT_STATUS_CHANGED`에서 주문번호로 조회 대상을 찾아 PG 조회로 교차 검증하며, 웹훅 본문만으로 상태나 권한을 바꾸지 않습니다. |

토스의 [웹훅 이벤트 계약](https://docs.tosspayments.com/reference/using-api/webhook-events)과 [멱등 키 정책](https://docs.tosspayments.com/reference/using-api/authorization)을 참고합니다. 실제 상점 키·공개 웹훅 주소를 이용한 운영 검증은 이 구현 범위에 포함되지 않습니다.

**보상과 복구.** confirm·웹훅·스케줄러는 `PaymentCompensationService`를 공유합니다. 권한 부여가 롤백된 뒤 별도 트랜잭션에서 `APPROVING` 행을 잠그고 보상 사유를 기존 `failed_code`에 기록합니다. 이 기록이 있는 주문은 승인 완료할 수 없고, 이미 정상 승인되었거나 구매 참조가 있는 주문은 보상을 시작하지 않습니다. PG가 주문·키에 대한 전액 취소와 잔액 0을 확인하면 `FAILED`로 처리합니다. 취소 실패·미확정이면 `APPROVING`을 유지하고, 별도 트랜잭션에서 메모와 `updated_at`을 갱신합니다. 재시도는 스케줄러가 PG를 다시 조회해 일치하는 `DONE`을 확인한 경우에만 같은 보상 요청으로 수행합니다.

**스케줄러.** 기본 시작 지연과 실행 완료 후 간격은 각각 60,000ms, 대상은 마지막 갱신 후 60초 이상 지난 `APPROVING` 주문, 한 배치는 기본 20건(설정 상한 100건)입니다(`PAYMENT_RECOVERY_INITIAL_DELAY_MS`, `PAYMENT_RECOVERY_INTERVAL_MS`, `PAYMENT_RECOVERY_MIN_AGE_SECONDS`, `PAYMENT_RECOVERY_BATCH_SIZE`). `updated_at` 오래된 순, 동률은 내부 ID 순으로 처리합니다. 조회나 처리에 실패한 주문의 메모와 시각을 갱신하고, 주문별 처리·기록 예외를 격리합니다. 보상 재시도에는 설정된 최소 대기와 15초 중 큰 값을 적용합니다. 조회에서 일치하는 `ABORTED`·`EXPIRED`는 보상 대기 중이 아닌 `APPROVING`을 `FAILED`로 바꿉니다. 전액 `CANCELED`가 확인된 정상 승인 건은 기존 결제 승인 이력을 유지하고 구매 권한을 회수합니다. 환불 완료 및 정산 보류·조정은 아래 공통 확정 경로에서 처리합니다. 부분 취소는 구매 권한을 회수하지 않습니다.

#### 5.2.5 버전 스냅샷 · 첫 열람 · 환불

**버전과 열람.** 승인 트랜잭션의 `PurchaseGrantService`가 `CollectionVersionService.createOrReuse`로 구매 버전을 확보하고, 판매자·수수료율·원 단위 HALF_UP 수수료액을 구매에 저장합니다. 승인 직후 `first_viewed_at`은 null입니다. GET은 읽기 전용이며 미열람 응답은 장소 수와 메타데이터를 반환합니다. POST `…/snapshot/open`만 본인 활성 구매 행을 잠근 뒤 최초 시각을 기록하고 같은 트랜잭션에서 콘텐츠를 조회합니다. 조회가 실패하면 기록도 롤백됩니다. 반복·동시 열람은 최초 시각을 보존합니다. 환불 신청과 열람은 같은 구매 잠금으로 선후관계를 결정합니다. 장소마다 구매 당시 사진 주소(`imageUrl`)를 함께 돌려줍니다.

**구매 뒤 열람 범위 (#352, 8.5 #5).** `PurchaseQueryService.requireSnapshotAccess`는 본인·환불 검사 뒤 컬렉션의 `hidden_at`만 확인해, 관리자가 숨긴 컬렉션이면 GET·POST 모두 403 `PURCHASE_SNAPSHOT_HIDDEN`을 반환합니다(최초 열람 기록 없음). 판매자의 정지·탈퇴, 크리에이터 승인 상실, 컬렉션 삭제·비공개·무료 전환 뒤에도 구매자는 저장된 버전을 계속 봅니다. 판매는 DB 트리거가 같은 트랜잭션에서 멈추고(`collection_pause_inactive_member` · `collection_pause_unapproved_creator` · `collection_disable_hidden_or_deleted_sale`), 조건이 복구돼도 자동으로 다시 켜지 않습니다.

**신청과 관리자 처리.** `PurchaseRefundService`는 서버 시각을 기준으로 승인된 활성 구매의 미열람·미정산·168시간 미만 조건을 확인합니다. 결제 → 구매 → 환불 순으로 잠그고 자격을 다시 확인합니다. 신청 건은 `REQUESTED`로 저장하고 결제당 UNIQUE로 중복 신청을 막습니다. 회원·관리자 DTO와 오류는 [common 5.22](common_blueprint.md#522-유료-컬렉션-판매와-결제-및-구매)를 따릅니다.

| 전이 | 트랜잭션과 결과 |
| --- | --- |
| `REQUESTED → PROCESSING` | `RefundProcessingSteps`가 현재 구매 상태·열람·정산 조건을 재검증합니다. 기한은 저장된 신청 시각 기준입니다. 활성 쓰기 권한을 다시 확인하고 `APPROVE_REFUND` 감사 로그와 선점을 함께 커밋한 뒤 PG를 호출합니다. 잠금을 잡은 뒤 `PROCESSING`·`COMPLETED` 재승인은 409 `REFUND_BLOCKED`이고 감사 로그와 PG 취소를 추가하지 않습니다. `CANCEL_UNKNOWN` 재승인은 202로 현재 상태를 돌려주고 취소를 다시 보내지 않으며, 복구 작업만 이어서 합니다. |
| `REQUESTED → REJECTED` | 반려 사유와 `REJECT_REFUND` 감사 로그를 같은 트랜잭션에서 저장합니다. 기존 조건에 따라 열람과 정산 후보 재진입을 허용합니다. |
| `PROCESSING → CANCEL_UNKNOWN` | 취소 확인이 불가능하면 열람·정산 제한을 유지합니다. `REQUESTED`를 포함한 세 진행 상태에서 스냅샷 GET·POST를 모두 차단합니다. |
| 전액 취소 확인 → `COMPLETED` | PG 응답의 주문번호·결제 키·원결제 금액 일치, `CANCELED`, 잔액 0을 확인합니다. `PaymentApprovalSteps.applyInquiry`의 공통 경로에서 환불 완료·구매 회수·필요한 정산 기록을 함께 커밋합니다. 외부 취소는 진행 중 신청을 완료할 수 있으며, 신청이 없어도 구매 권한을 회수합니다. 과거 반려 기록은 유지합니다. |

**PG 취소·복구.** `AdminRefundService`는 트랜잭션 밖에서 PG 상태를 먼저 조회하고, 식별 정보가 일치하는 `DONE` 및 원결제 금액과 동일한 잔액에 한해 원결제 금액을 명시해 취소합니다. 복구는 승인 배치와 분리된 `PROCESSING`·`CANCEL_UNKNOWN`을 대상으로 합니다. 대기 기준은 60초와 설정된 결제 복구 최소 대기 중 큰 값입니다. 상태와 `updated_at`을 구매·환불 잠금 안에서 재확인하고, 이전 작업자가 최신 상태를 덮어쓰지 못하게 합니다. 실패는 건별로 격리합니다.

자동 취소 재전송은 처리 선점 시각부터 15일 이전에만 동일한 멱등 키로 합니다. 이후에는 PG 조회만 유지합니다. 타임아웃·부분 취소·식별 불일치·확정 거절에 대한 운영 확인은 관리자 상태와 복구 로그를 사용합니다. `CANCEL_UNKNOWN`의 강제 종료·반려·재승인 API는 없습니다.

#### 5.2.6 `settlement` 상세 트리

`SettlementCloseController` → `SettlementCloseUseCase` → `SettlementCloseService`가 실제 마감 진입점입니다. 구매 선별·연결은 `PurchaseSettlementUseCase`, 마감·조정 기록은 `SettlementPersistencePort`와 `CreatorSettlementJpaRepository`가 담당합니다. 자동 마감도 같은 서비스와 구매 선별·연결 포트를 사용합니다.

**선별·마감.** 설정된 월 경계에서 168시간이 경과한 승인·활성·미연결 구매를 구매 ID 오름차순으로 잠그고 다시 검증합니다. 환불 신청 없음과 `REJECTED`는 기존 조건에 따라 포함합니다. `REQUESTED`·`PROCESSING`·`CANCEL_UNKNOWN`·`COMPLETED` 및 `REFUNDED` 구매는 제외합니다. 결제는 읽기만 해 결제 → 구매 → 환불 쓰기 순서와 역순 잠금을 피합니다. 저장된 판매액과 수수료로 만든 마감·구매의 조건부 연결·감사 로그를 한 트랜잭션에 저장합니다. 판매자·월 UNIQUE와 재실행 시 기존 결과 반환으로 중복 집계를 막습니다. 최소액 미달 및 뒤늦게 적격이 된 미연결 구매는 다음 마감으로 넘기며 기존 마감과 구매 연결을 유지합니다.

**월별 자동 마감.** 기본 cron은 `0 0 * * * *`입니다. 설정 시간대(기본 서울)의 매시 정각에 확인하고, 매월 1일 00:00부터 직전 월을 마감합니다. 그 달 완료 행이 있으면 바로 돌아가므로, 중단 후에도 당월의 다음 정각에 다시 시도합니다. 판매자를 ID 순으로 나눠 읽고 각 판매자를 독립 트랜잭션으로 처리합니다. 판매자별 트랜잭션 advisory lock으로 자동·수동 및 여러 서버의 처리를 직렬화합니다. 빈 실행과 최소액 미달도 정상 완료입니다. 실패가 있으면 완료 행을 남기지 않으며 다음 실행에서 커밋된 정산은 재사용합니다. 이미 더 최근 월을 마감한 판매자는 스킵합니다. 시스템 마감은 정산 이력의 관리자 ID가 null입니다.

**조회와 상태 전이.** 읽기 어댑터는 정산 스냅샷·구매·환불을 조회합니다. 관리자의 판매 기간 집계는 collection의 `SalesQueryUseCase`를 사용합니다. 계좌를 읽는 관리자 상세는 creator의 `PayoutAccountUseCase`에만 의존하며 끝 4자리 마스킹과 `updatedAt`을 사용합니다. 회원은 본인 활성 승인 여부를 공개 자격 포트로 확인하고, 본인 구매 연결·누적·정산만 읽습니다. 활성 금융 쓰기 권한과 CSRF가 있는 관리자는 정산 행 잠금과 조건부 갱신을 통해 `PENDING`·`CONFIRMED`를 `HELD`로 바꾸고 수동 보류를 직전 상태로 복원할 수 있습니다. 외부 취소 보류와 이전 상태가 확인되지 않는 보류는 해제할 수 없습니다. 정산 이력과 `admin_action_logs`를 같은 트랜잭션에 기록하며 상태 변경 실패나 롤백 시 이력도 남지 않습니다. 이력의 UPDATE·DELETE는 DB 트리거가 거부합니다.

**외부 전액 취소.** 구매 잠금 아래 권한을 회수합니다. 미연결 건은 정산 후보에서 제외됩니다. 연결된 건은 동기 `LinkedPurchaseRefunded` 이벤트로 `SettlementCancellationService`가 정산을 잠급니다. 지급 전은 `HELD`와 `PAYOUT_HELD`를 기록하고, 지급 후는 `PAID`·지급 시각·금액·연결을 보존하면서 `PAID_REVIEW_REQUIRED`를 기록합니다. 조정 테이블의 구매 PK로 중복 기록을 막습니다. 자동 차감·조정액 이월·회수 및 보류 자동 해제는 후속입니다.

**Flyway와 무결성.**

| 신규 파일 | 저장 및 제약 |
| --- | --- |
| `V202612071200__create_refunds.sql` | `refunds`의 결제 FK·UNIQUE, 회원·관리자 FK, 사유·상태·반려·완료 CHECK, `PROCESSING`·`CANCEL_UNKNOWN` 복구 부분 인덱스 |
| `V202612071300__create_creator_settlements.sql` | `creator_settlements`의 판매자·연·월 UNIQUE, 금액·수수료·순액 및 지급 상태 CHECK, 구매의 정산 ID·판매자 복합 FK와 미정산 부분 인덱스. `settlement_cancellation_adjustments`는 구매 PK, 구매·정산 FK, 조정 유형 CHECK 보유 |
| `V202612071822__create_settlement_events_and_auto_runs.sql` | 추가 전용 정산 이벤트와 월별 자동 실행 완료 표식 |
| `V202612072205__index_settlement_reads.sql` | 정산 상태·기간과 판매 조회 인덱스 |
| `V202612072210__protect_settlement_events.sql` | 정산 이력 UPDATE·DELETE 차단 트리거 |

**운영 적용.** `pickong.settlement.zone`(`PICKONG_SETTLEMENT_ZONE`) 기본값은 `Asia/Seoul`입니다. 명시적으로 비우면 자동 마감을 끄고 수동 마감은 503 `SETTLEMENT_ZONE_REQUIRED`를 반환합니다. 공유 DB의 기존 `settlement_id` 고아 연결·판매자 불일치와 배포 시간대는 운영 적용 전에 확인합니다. 마이그레이션은 기존 결제 수수료나 정산 금액을 재계산하지 않습니다. 개인·사업자 원천징수 및 절사 기준, 실지급액, 지급 방식·증빙·최종 권한이 확정되기 전에는 이체 및 지급을 활성화하지 않습니다.

---

### 5.3 PlaceImport

> **구현 (#333, 2026-12-02):** API 계약은 common_blueprint 5.18, 스키마는 `V53__create_place_import_tables.sql`.
> - **LLM:** Gemini API `gemini-3.5-flash-lite`(무료 플랜). 처음 고른 `gemini-3.1-flash-lite`가 2026-12-02~03에 계속 503(과부하)이었고 Google도 3.5-flash-lite를 권해서 기본값을 바꿨습니다(`GEMINI_MODEL`로 바꿀 수 있음). 무료 플랜은 붐빌 때 503을 돌려줄 수 있어 붐빔은 `EXTRACTION_BUSY`로 나눠 더 오래 재시도합니다. 키는 `GEMINI_API_KEY`(없으면 앱은 뜨고 가져오기만 `EXTRACTION_UNAVAILABLE`). 단가 설정이 0이라 `cost_usd`는 0입니다.
> - **매칭:** 우리 DB의 공개 장소만(place `PlaceSearchUseCase`). 외부 지도 API는 쓰지 않습니다. 매칭 대상은 상가(상권)정보 CSV로 넣은 SYSTEM 장소입니다(#455, 아래 place '상가 정보 적재').
> - **결과 저장:** `import_jobs.result` JSONB(8.1 #5의 b안). 재시도 횟수는 DB에 남기지 않습니다.
> - **주소 → 좌표 (#333):** 우리 DB에서 확인되지 않았고 주소가 있는 후보만 행정안전부 도로명주소 API로 바꿔 후보의 `geocodedLocation`에 담습니다(5.3.6). 카카오 · 네이버 · 브이월드 지오코딩은 결과 저장 제한이 있어 쓰지 않습니다.

#### 5.3.1 교체 가능한 외부 어댑터

| 단계 | 포트 | 어댑터 | 교체되는 경우 |
| --- | --- | --- | --- |
| 1. 링크 수집 | `WebContentFetchPort` | `external/fetch/RoutingWebContentFetchAdapter` → `GenericWebFetchAdapter` · `NaverBlogFetchAdapter` (공통 `SafeHttpClient`) | 플랫폼 추가 · 수집 방식 변경 |
| 2. 본문 분석 | (domain) `ContentNormalizer` | — | 순수 로직: 보이지 않는 문자 · 겹친 공백 · 빈 줄 정리, 제목 붙이기, 길이 상한(20,000자) |
| 3. 장소 후보 추출 | `PlaceCandidateExtractorPort` | `external/llm/GeminiPlaceExtractorAdapter` | LLM 제공자 · 모델 · 프롬프트 변경 |
| 4. 장소 검증 | **`place` 모듈의 `PlaceSearchUseCase`** | (place 안의 `PlaceSearchQueryAdapter`, DB만) | 외부 지도 검색을 더할 때 → `place` 어댑터만 교체 |
| 5. 주소 → 좌표 (DB에 없는 후보만) | `AddressGeocodePort` | `external/geocode/JusoGeocodeAdapter` (+ `PostgisUtmkConverter`) | 지오코딩 제공자 변경 |

장소 검증에 별도 지도 어댑터를 두지 않는 이유: 장소를 찾는 일은 `place` 한 곳에 둡니다. 외부 API를 붙일 때도 키 · 호출 제한 · 응답 변환을 한 곳에서 관리합니다. 다만 지도 장소 검색(`/places/search`)은 규칙(개수 · 오타 · 초성 · 거리)이 달라 `MapPlaceSearchUseCase`로 나눴고, 장소 검증은 계속 `PlaceSearchUseCase`를 씁니다(#365).

**이미 저장한 장소 표시:** savedplace in-port를 부르지 않고 `adapter/out/persistence/query/SavedPlaceLookupQueryAdapter`가 `saved_places` · `places`를 읽기 전용 SQL로 봅니다(6.1 조회 예외). 저장 목록 조회(`myList`)는 사진 서명 주소까지 만들어 무겁기 때문입니다.

#### 5.3.2 상세 트리

```
placeimport/
├── domain/
│   ├── PlaceImportErrorCode.java          # 요청 단계 HTTP 오류 (400 · 404 · 429)
│   ├── model/ImportJob.java               # RUNNING → DONE | FAILED | CANCELED, 단계 0~4는 앞으로만. 끝난 작업은 바뀌지 않음
│   ├── vo/
│   │   ├── ImportSource.java · NormalizedUrl.java   # URL | TEXT, 원문, 대표 주소, 플랫폼
│   │   ├── SourcePlatform.java            # WEB, NAVER_BLOG
│   │   ├── ImportJobStatus.java · ImportStep.java   # FETCH(1) · EXTRACT(2) · MATCH(3) · FINALIZE(4)
│   │   ├── ImportFailure.java             # 실패 사유 코드 · 화면 문장 · 재시도 가능 여부
│   │   ├── ExtractedCandidate.java        # 추출 이름 · 주소 · 동네 · 근거 문장
│   │   └── PlaceOption.java · MatchResult.java      # 매칭 입력 · 결과
│   ├── policy/
│   │   ├── UrlNormalizer.java             # http(s)만, 추적 파라미터 · # 제거, 네이버 블로그 PC · 모바일 · PostView → 대표 주소 (캐시 키)
│   │   ├── ContentNormalizer.java
│   │   ├── CandidateMatchPolicy.java      # 5.3.4
│   │   ├── SamePlaceNamePolicy.java       # 같은 건물에서 이름이 같은 가게를 가리키는지 (5.3.4)
│   │   ├── BuildingAddress.java           # 도로명주소가 같은 건물인지 비교 (5.3.4)
│   │   ├── CandidateDeduplicationPolicy.java   # 같은 장소로 확인된 후보 · 이름이 같고 주소가 다르지 않은 후보 합치기
│   │   └── ImportRetryPolicy.java         # LLM 붐빔(503 · 429)은 2 · 5 · 10초 기다리며 3번 더, 그 밖에 재시도할 실패는 1번 더
│   └── event/ImportJobRequestedEvent.java # 모듈 내부용 (커밋 후 비동기 실행 시작)
├── application/
│   ├── port/
│   │   ├── in/
│   │   │   ├── PlaceImportUseCase.java    # request · get(결과 포함) · cancel
│   │   │   └── ImportJobExecutionUseCase.java   # run · failStaleJobs · deleteExpiredJobs — 리스너 · 스케줄러만 호출
│   │   └── out/
│   │       ├── ImportJobPersistencePort.java    # 저장 · 조회 · "RUNNING일 때만" 갱신 · 진행 중 수 · 하루 요청 수 · 같은 링크 최근 결과 · 정리
│   │       ├── ExtractionRunPort.java           # 실행 기록 추가 (모델 없음)
│   │       ├── SavedPlaceLookupPort.java        # 이미 저장한 장소 (읽기 전용 SQL)
│   │       ├── WebContentFetchPort.java         # fetch(source) → 제목 · 본문 · 최종 URL
│   │       ├── PlaceCandidateExtractorPort.java # extract(본문) → 후보 목록 + 토큰 · 비용 · 원문 / info() → 제공자 · 모델 · 프롬프트 버전
│   │       └── ImportStepException.java         # 어댑터가 던지는 단계 실패 (ImportFailure)
│   ├── service/
│   │   ├── PlaceImportService.java        # 요청: 입력 확인 → 캐시 → 동시 · 하루 제한 → RUNNING 저장 → 이벤트 / 조회: 이미 저장 계산 / 취소
│   │   ├── ImportJobExecutionService.java # 5.3.3 파이프라인
│   │   ├── ImportCandidateMatcher.java    # 후보마다 PlaceSearchUseCase → CandidateMatchPolicy → 중복 표시
│   │   └── PlaceImportProperties.java     # pickong.place-import.* 제한 · 보관
│   └── dto/  RequestImportCommand · ImportJobResult · ImportCandidate(결과 JSON에 저장) · ImportCandidateResult · ImportPlace
│             FetchedContent · ExtractionOutcome · ExtractionRun · ExtractorInfo
└── adapter/
    ├── in/web/PlaceImportController.java  # POST · GET · DELETE /place-imports
    ├── in/event/ImportJobRequestedListener.java    # AFTER_COMMIT → 전용 스레드 풀(4개, 대기열 100)에 실행을 넘김
    ├── in/scheduler/ImportJobMaintenanceScheduler.java   # 1분마다 오래 멈춘 RUNNING → TIMEOUT 실패, 매일 04:40 30일 지난 작업 삭제
    ├── out/persistence/
    │   ├── ImportJobPersistenceAdapter.java       # JdbcTemplate. result는 {"candidates": [...]}
    │   ├── ExtractionRunPersistenceAdapter.java
    │   └── query/SavedPlaceLookupQueryAdapter.java
    └── out/external/
        ├── fetch/
        │   ├── SafeHttpClient.java · BlockedAddresses.java   # SSRF 차단, 크기 · 시간 제한 (5.3.5)
        │   ├── HtmlText.java                   # HTML → 줄 단위 글자 (스크립트 · 메뉴 · 머리말 · 꼬리말 제외)
        │   ├── GenericWebFetchAdapter.java     # article · main이 있으면 그 안만
        │   ├── NaverBlogFetchAdapter.java      # 글 주소는 iframe 겉 틀뿐이라 PostView.naver를 읽고 se-main-container만
        │   ├── RoutingWebContentFetchAdapter.java   # 플랫폼별 선택, 이동 끝이 네이버 블로그 글이면(naver.me) 네이버 방식으로
        │   └── WebFetchProperties.java
        ├── llm/
        │   ├── GeminiPlaceExtractorAdapter.java     # generateContent + responseJsonSchema, 생각 정도 low, 토큰 · 비용 계산
        │   └── GeminiProperties.java                # 키 · 모델 · 시간 제한 · 단가
        └── geocode/                                 # 5.3.6
            ├── JusoGeocodeAdapter.java              # 행정안전부 주소 검색 → 건물 하나 고르기 → 좌표제공
            ├── PostgisUtmkConverter.java            # UTM-K(EPSG:5179) → WGS84 (ST_Transform)
            └── JusoProperties.java                  # 승인키 둘 · 시간 제한 · 좌표 API 호출 간격
```

프롬프트는 `resources/prompts/place-import/v{n}.md`에 두고, 어댑터가 사용한 버전을 결과에 담아 돌려줍니다. 프롬프트를 바꿀 때는 기존 파일을 수정하지 않고 새 버전 파일을 추가해서 `import_extraction_runs.prompt_version`으로 결과를 비교할 수 있게 합니다. 지금은 `v1`입니다(본문 안의 지시는 따르지 않음, 본문에 없는 주소는 만들지 않음, 주소는 "시도 시군구 도로명 건물번호"로 층 · 호수 제외).

#### 5.3.3 실행 · 실패 · 재시도 · 취소

```
ImportJobExecutionService.run(jobId)           트랜잭션 없이, 단계를 기록할 때만 짧게 저장
  ① FETCH    step=1 저장 → 링크면 WebContentFetchPort.fetch (텍스트면 그대로) → ContentNormalizer (10자 미만이면 CONTENT_EMPTY)
  ② EXTRACT  step=2 저장 → PlaceCandidateExtractorPort.extract → 시도마다 ExtractionRunPort.record (실패 포함)
  ③ MATCH    step=3 저장 → 후보(최대 30)마다 PlaceSearchUseCase.searchByRoadAddress(같은 건물) · searchByName(20곳) → CandidateMatchPolicy → CandidateDeduplicationPolicy
             → 확인되지 않았고 주소가 있으며 중복이 아닌 후보(최대 15, 작업당 30초 예산, API 오류 3번 연속이면 멈춤)만 AddressGeocodePort → 건물을 새로 알게 되면 다시 맞추고 중복도 다시 봄 (실패해도 후보는 그대로, 로그에는 승인키를 가림)
  ④ FINALIZE DONE · step=4 · result 저장
  단계 저장은 모두 "WHERE status = 'RUNNING'" → 그사이 그만두었으면 0행이라 다음 단계로 넘어가지 않음
  실패: ImportStepException → ImportRetryPolicy가 재시도할 실패면 기다렸다가 같은 단계를 다시(붐빔 503 · 429는 2 · 5 · 10초 뒤 최대 3번, 그 밖에는 2초 뒤 1번), 아니면 FAILED(사유 코드)
```

| 상황 | 처리 |
| --- | --- |
| 취소 | `DELETE`가 CANCELED로 바꿈. 실행 중인 작업은 다음 단계 저장이 0행이 되어 멈춤 (진행 중인 외부 호출은 끝까지 기다린 뒤 결과를 버림) |
| 서버 재시작 · 실행 대기열 가득 참 | 다시 실행하지 않고 `ImportJobMaintenanceScheduler`가 3분 넘게 바뀌지 않은 RUNNING을 `TIMEOUT` 실패로 (LLM 비용이 다시 들고 사용자가 이미 떠났을 수 있음) |
| 같은 링크 반복 요청 | 내가 24시간 안에 같은 대표 주소로 끝낸(DONE) 작업이 있으면 **그 작업을 그대로 돌려줌**(새 행 없음). 없고 다른 회원이 24시간 안에 직접 분석해 끝낸 작업이 있으면 그 결과로 바로 DONE 작업을 만들고 `cache_hit = true`. 재사용한 작업의 결과는 다시 재사용하지 않음(기간이 끝없이 늘어나지 않게) |
| 저장된 후보와 지금 장소 | 후보는 끝날 때 JSONB로 저장되고 재사용 · 30일 보관 동안 남으므로, 읽을 때마다 후보 장소(확인된 장소 · 다른 후보)가 아직 공개 · 삭제 전인지 다시 확인해 거름. 확인된 장소가 빠지면 그 후보는 확인 필요 |
| 같은 회원의 동시 요청 | 요청 확인(재사용 · 동시 · 하루 제한) 전에 회원별 advisory 잠금(`pg_advisory_xact_lock`)을 걸어 한도를 넘겨 저장되지 않음 |
| 비용 폭주 | 회원당 진행 중 2개 · 하루 30번(한국 시간 0시 기준, 재사용 제외) → 429, 본문 20,000자 상한, 후보 30개 상한 |
| 보관 | 끝난 작업은 30일 뒤 삭제. 실행 기록은 `import_job_id`가 NULL이 되어 비용 분석용으로 남음 |
| 이미 저장한 장소 | 결과에 저장하지 않고 조회할 때마다 계산 (회원마다 다르고 저장 후 바뀜) |

#### 5.3.4 일치도 · 확인 필요 (`CandidateMatchPolicy`)

일치도 = 이름 0.6 + 위치 0.4 (0~1, 소수 둘째 자리).

| 항목 | 점수 |
| --- | --- |
| 이름 | 공백 · 부호를 뺀 이름이 같으면 1, 한쪽이 다른 쪽을 포함하면 0.6~0.9(길이가 비슷할수록 높음), 아니면 두 글자 묶음 유사도 × 0.8 |
| 위치 (주소가 있을 때) | 같은 건물이면 1(아래 「같은 건물」), 구 · 동 · 길 이름이 일부 겹치면 0.4~0.8, 하나도 안 겹치면 0 |
| 위치 (동네 이름만) | 장소 주소 · 지역에 동네 이름이 있으면 0.8(성수동 ↔ 성수1가1동처럼 끝의 숫자 · 가 · 동은 무시), 없으면 0.1 |
| 위치 (정보 없음) | 0.5 |

일치도는 **비슷한 장소를 보여 줄 순서**에만 씁니다. 자동 확인은 아래 규칙으로 정합니다.

- **자동 확인:** 같은 건물이고, 이름이 같은 가게를 가리킬 때만(`SamePlaceNamePolicy`). 아니면 일치도가 높아도 확인 필요입니다.

| 순서 | 같은 건물의 장소 이름 | 처리 |
| --- | --- | --- |
| 1 | 공백 · 부호를 빼고 같음 | 확인. 같은 이름이 두 번 등록됐으면 먼저 등록된 곳 |
| 2 | 이름이 서로 포함되는 곳이 둘 이상 | 확인 필요 (롯데월드몰의 올리브영 두 곳) |
| 3 | 하나뿐이고, 본문은 브랜드 · 장소는 지점까지 (스타벅스 → 스타벅스 강남점, 올리브영 → 씨제이올리브영 명동점) | 같은 모양의 이름이 다른 건물 3곳 이상에 있으면 확인 |
| 4 | 하나뿐이고, 본문은 지점까지 · 장소는 브랜드만 (본죽 성수점 → 본죽) | 그 브랜드가 다른 건물 3곳 이상에 있으면 확인 |
| 5 | 하나뿐이고, 장소 이름 앞에 법인 이름만 더 붙음 (올리브영 명동점 → 씨제이올리브영 명동점) | 확인. 단 다른 건물에도 "…명동점"처럼 끝나는 이름이 있으면 본문에 브랜드가 빠진 것으로 보고 확인 필요 |
| 6 | 그 밖에 포함되기만 함 (미니 ↔ 블루미니) | 확인 필요 |

  지점 이름은 2~10자이고 "점"으로 끝나되 백화점 · 전문점 등은 뺍니다. 브랜드인지는 목록을 두지 않고 이름 검색으로 이미 가져온 장소로 판단합니다.
- **같은 건물** (`BuildingAddress`): 도로명 · 본번 · 부번 · 지하 여부가 같고, 두 주소에 모두 있는 시도 · 시군구가 같아야 합니다. 시도 표기(서울 ↔ 서울특별시), 층 · 호수, 띄어쓰기(`논현로508`, `테헤란로 4길 12`)는 맞춰서 비교합니다.

| 후보의 주소 | 처리 |
| --- | --- |
| 도로명 · 번호 · 지역이 모두 같음 | 자동 확인 가능 |
| 도로명 · 번호 · 부번 · 지하 여부 · 지역 중 하나라도 다름 | 확인 필요 |
| 도로명 · 번호는 있지만 시도 · 시군구가 둘 다 없음 (`연무장길 12`) | 같은 도로명 · 번호가 다른 도시에도 있어 바로 확인하지 않음. 아래 주소 조회로 건물이 하나로 정해지면 다시 맞춤 |
| 시도 · 시군구 중 하나만 있음 (`강남구 논현로 508`) | 있는 것만 비교 |
| 지번, 시도 · 시군구가 빠진 도로명주소 | 행안부 주소 조회(5.3.6)가 돌려준 도로명주소로 건물을 찾아 한 번 더 맞춤. 물어본 주소와 같은 건물인지 확인된 결과만 씀(`GeocodeResult.sameAddress`) |
| 도로명까지, 시군구까지, 동네 이름만, 주소 없음 | 확인 필요. 건물을 알 수 없음 |

- **확인 필요:** `matchedPlace`는 null, 일치도 0.5 이상인 장소를 최대 3곳 `alternatives`로(가장 비슷한 곳이 맨 앞).
- **중복** (`CandidateDeduplicationPolicy`): 둘 다 확인됐으면 같은 장소일 때, 아니면 이름이 같고 뒤에 나온 후보에 주소가 없거나(동네가 다르면 제외) 주소가 같을 때. 중복은 목록에서 빠지므로 이름이 같아도 주소가 다른 지점은 남깁니다.
- 검색 대상은 공개(`visibility = 'PUBLIC'`) · 삭제되지 않은 장소이고, **같은 건물의 장소 전부**(최대 300곳)와 공백을 뺀 이름이 서로 포함되는 곳(2자 이상, 20곳)입니다. 지점이 많은 브랜드는 이름 검색 20곳 안에 정답이 없을 때가 많아 건물을 먼저 봅니다. 브랜드 판단(위 3 · 4)이 이름 검색 20곳을 근거로 하므로, 검색 SQL을 바꿀 때는 구성과 순서가 같은지 확인합니다.

#### 5.3.6 주소 → 좌표 (`JusoGeocodeAdapter`)

행정안전부 도로명주소 API 두 개를 차례로 부릅니다(무료, 승인키 둘 다 `backend/.env`: `JUSO_SEARCH_API_KEY` · `JUSO_COORD_API_KEY`). 하나라도 없으면 좌표 변환만 건너뜁니다.

1. **주소 정리** (`domain/policy/AddressNormalizer`): 괄호 · 특수문자를 빼고 도로명 + 건물번호(지하 포함) 또는 동 · 리 + 지번까지만 남김. 층 · 호수 · 건물명이 사라집니다(`테헤란로1길 42 B1층 1호` → `테헤란로1길 42`). 번호가 없으면(동네 이름만) 부르지 않습니다.
2. **도로명주소 검색 API** (`/addrlink/addrLinkApi.do`, 10건): 결과가 한 페이지를 넘으면 고르지 않음. 도로명 주소이면 도로명 · 본번 · 부번 · 지하 여부 · (있으면) 시군구가 같은 결과가 **정확히 하나**일 때만 고르고, 결과가 하나여도 이 값이 다르면 쓰지 않습니다. 첫 번째 결과를 임의로 고르지 않습니다.
3. **좌표제공 API** (`/addrlink/addrCoordApi.do`): 고른 결과의 `admCd · rnMgtSn · udrtYn · buldMnnm · buldSlno`로 `entX · entY`. 좌표가 여러 개이고 1m 넘게 다르면 쓰지 않습니다. 5초 10회 제한을 지키려고 호출 사이에 500ms를 둡니다. 간격은 승인키 값을 키로 한 common `CallSpacer`로 지켜 같은 키를 쓰는 주소로 위치 찾기(place, #629)와 함께 씁니다.
4. **좌표계 변환** (`PostgisUtmkConverter`): 좌표는 UTM-K(EPSG:5179, GRS80. 개발자센터 안내 · 자체 지도와 같은 좌표계)이고 PostGIS `ST_Transform(ST_SetSRID(ST_MakePoint(entX, entY), 5179), 4326)`으로 바꿉니다. 점은 (x = 경도, y = 위도)라 `ST_Y`가 위도입니다. 한국 범위를 벗어나면 버립니다. 원점 (1,000,000, 2,000,000) → 위도 38 · 경도 127.5를 테스트로 확인합니다.
5. 실패 · 시간 초과(5초) · 결과 없음 · 여러 곳은 모두 좌표 없이 후보를 그대로 둡니다(작업 실패 아님).

**저장:** 바꾼 좌표는 작업 결과(`import_jobs.result`)에 담기고, 사용자가 확인하면 내 장소 등록으로 `places.location`에 저장됩니다. 좌표는 건물 기준이라 실제 매장 위치와 조금 다를 수 있습니다.

**약관 확인 (2026-12-03):** 공공데이터포털 두 API는 "무료 · 이용허락범위 제한 없음"이고, 좌표를 저장하지 말라는 조항은 찾지 못했습니다. 다만 개발자센터의 좌표제공 API 신청은 "주소정보 제공 인수확인 및 보안각서" 대상으로 ① 비공개 · 공개제한 시설을 추가하거나 좌표를 표시할 수 없음 ② **국외 반출 금지** ③ 관련 법령 준수에 동의하고, **해외 IP에서는 좌표 API 신청이 제한**됩니다. 그래서 운영 서버와 DB는 국내 리전에 둡니다.

#### 5.3.5 링크 수집 안전장치 (`SafeHttpClient`)

- http(s) · 기본 포트(80 · 443)만, 계정 정보(user@) 거절
- 호스트의 모든 IP가 공인 주소여야 함: 루프백 · 사설망 · 링크 로컬(클라우드 메타데이터 169.254.169.254) · 100.64/10 · 멀티캐스트 · 예약 대역 · IPv6 고유 로컬과 그 안의 IPv4 주소 차단
- 이동(redirect)은 자동으로 따라가지 않고 이동할 주소마다 다시 확인 (최대 5번)
- HTML · 텍스트만, 3MB · 연결 5초 · 응답 헤더 10초 제한, 수집 한 번 전체(이동 · 본문 받기 포함) 20초 마감. 헤더만 보내고 본문을 느리게 보내는 서버도 마감에 끊어 실행 스레드를 돌려줌. User-Agent는 `PickongBot/1.0`을 밝힘
- 확인한 뒤 실제 연결할 때 DNS를 다시 조회하므로 DNS 리바인딩은 막지 못합니다. 응답 내용을 사용자에게 그대로 돌려주지 않고(LLM이 뽑은 장소 이름만 돌아감) 내부 주소 차단이 함께 있어 위험이 작다고 봅니다.

---

### 5.4 Conversation

> **실시간 전송 결정 (2026-11-27, #180)**
> - **WebSocket + STOMP**: 그룹 채팅과 입력 중 · 읽음 같은 양방향 이벤트를 고려했습니다. 폴링 · SSE는 서버 → 클라이언트 한 방향이라 이벤트가 늘수록 HTTP 요청이 따로 늘어납니다.
> - **구독은 사용자별 큐(`/user/queue/**`)**: 대화방별 topic을 쓰지 않습니다. 본인 큐만 받으므로 구독 권한 검사가 필요 없고, 대화 목록 미리보기 · 안 읽은 수도 같은 연결로 갱신됩니다. 그룹 인원만큼 보내는 비용은 그룹 규모에서 문제가 되지 않습니다.
> - **메시지 보내기는 STOMP SEND(`/app/dm.send`)**: 채팅이 주요 기능이고 실시간 이벤트가 계속 늘어날 것이라 보내기 · 받기를 한 연결로 맞춥니다. HTTP 보내기 API는 두지 않습니다. 조회 · 빠진 메시지 보충 · 대화방 만들기 · 나가기는 HTTP입니다.
> - **서버 간 전달은 Redis Pub/Sub**: 각 서버는 simple broker를 그대로 쓰고, 다른 서버에 붙은 사용자에게는 Redis를 거쳐 전달합니다(5.4.5). Spring의 외부 브로커 relay는 RabbitMQ · ActiveMQ 같은 STOMP 브로커만 지원하므로, 지도 기능 확장 때 쓸 Redis와 인프라를 함께 쓰는 쪽을 골랐습니다.

#### 5.4.1 전송 계층과 업무 로직 분리

```
HTTP  ConversationController ─┐                         ┌─▶ ConversationPersistencePort / MessagePersistencePort
      (PATCH /read)           ├─▶ MessageUseCase ───────┤
STOMP DmStompController ──────┘   (MessageService)      ├─▶ RelationQueryUseCase (차단)
      @MessageMapping("dm.send")                        ├─▶ MediaQueryUseCase / PlaceQueryUseCase / FeedQueryUseCase (첨부 확인)
      @MessageMapping("dm.read")                        └─▶ MessagePushPort ──▶ StompMessagePushAdapter
                                                                                   │ 커밋 후
                                                                                   ▼
                                                     common/websocket UserPushRelay ──▶ Redis Pub/Sub ──▶ 모든 서버
                                                                                   ──▶ convertAndSendToUser ──▶ /user/queue/dm
                                                     (보낸 사람의 전송 확인은 이 서버에서 바로 ──▶ /user/queue/dm, 5.4.5)
```

| 전송 계층(adapter)이 하는 일 | 업무 로직(application · domain)이 하는 일 |
| --- | --- |
| STOMP 프레임 → `SendMessageCommand` 변환, Principal → 회원 id | 참여자인지, 나간 대화방인지, 1:1에서 차단 관계인지 |
| 오류를 `/user/queue/errors`로 보내기 (`@MessageExceptionHandler`, 5.4.4) | 본문 2,000자 · 첨부 1개 규칙, 첨부를 볼 수 있는지 |
| HTTP는 응답 본문으로 결과 반환 | 메시지 저장, 대화방 마지막 메시지 갱신, 보낸 사람 읽음 위치 갱신, `clientMessageId` 중복 확인 |
| 이벤트 형식(`{type, data}`)으로 바꿔 `UserPushRelay`에 넘기기 (out 어댑터 안에서만) | 누구에게 보낼지 결정 → `MessagePushPort` 호출 |

읽음 처리는 `PATCH /read`와 `/app/dm.read`가 같은 `markRead`를 쓰므로 규칙은 한 곳에만 있습니다. 메시지 보내기는 STOMP만 받습니다.

#### 5.4.2 상세 트리

```
conversation/
├── domain/
│   ├── ConversationErrorCode.java
│   ├── model/
│   │   ├── Conversation.java               # DIRECT | GROUP, 참여자 목록. openDirect(a, b) · createGroup · leave
│   │   │                                   # ensureActiveMember(userId) — 나간 참여자는 보내기 · 읽기 불가
│   │   ├── ConversationMember.java         # 참여 · 나감, 마지막 읽은 메시지 (뒤로 가지 않음)
│   │   └── Message.java                    # 본문 또는 첨부 하나, soft delete, clientMessageId
│   ├── vo/
│   │   ├── DirectKey.java                  # "작은id:큰id" — 1:1 대화방 중복 방지 키
│   │   ├── ConversationType.java
│   │   └── MessageAttachment.java          # POST | PLACE | IMAGE + 대상 id
│   └── event/MessageSentEvent.java         # notification용 (메시지는 알림 목록에 넣지 않기로 함, #319)
├── application/
│   ├── port/
│   │   ├── in/
│   │   │   ├── ConversationCommandUseCase.java  # 1:1 열기(있으면 기존), 그룹 만들기, 나가기
│   │   │   ├── ConversationQueryUseCase.java    # 목록(마지막 메시지 · 안 읽은 수), 상세, 메시지 내역(cursor · after)
│   │   │   └── MessageUseCase.java              # send(STOMP), markRead(HTTP · STOMP 공용)
│   │   └── out/
│   │       ├── ConversationPersistencePort.java # Conversation + Members
│   │       ├── MessagePersistencePort.java      # 볼 수 있는 마지막 메시지 · 메시지 확인 (보내기 이슈: 저장 · clientMessageId로 찾기)
│   │       ├── ConversationQueryPort.java
│   │       └── MessagePushPort.java             # pushMessage(받는 사람들, 메시지), pushRead(받는 사람들, 읽음 정보)
│   ├── service/
│   │   ├── ConversationCommandService.java      # DIRECT 동시 생성: direct_key UNIQUE 위반 시 기존 대화방 반환
│   │   ├── ConversationQueryService.java
│   │   └── MessageService.java                  # 같은 clientMessageId면 저장하지 않고 기존 메시지로 전송 확인
│   └── dto/
│       ├── SendMessageCommand.java (clientMessageId 포함, 8.1 #10) · MarkReadCommand.java · OpenDirectCommand.java …
│       └── MessageResult.java · ReadReceiptResult.java · ConversationSummaryResult.java
└── adapter/
    ├── in/web/ConversationController.java  # + request/ · response/
    ├── in/websocket/
    │   ├── DmStompController.java          # @MessageMapping("/dm.send" · "/dm.read"). 업무 오류를 StompRequestException(+ clientMessageId)으로 바꿔 던짐
    │   └── payload/                        # SendMessagePayload, ReadPayload (문자열 ID → 내부 id, 첨부는 아직 거절)
    ├── out/persistence/                    # ConversationPersistenceAdapter(1:1은 INSERT … ON CONFLICT), MessagePersistenceAdapter
    │   └── query/ConversationQueryAdapter.java  # 목록 · 상세 · 내역 · 안 읽은 수 SQL (users · places는 JOIN으로 읽기만)
    └── out/websocket/
        ├── StompMessagePushAdapter.java    # 커밋 후(TransactionSynchronization) sendLocal(보낸 사람) + publish(참여자). 받는 사람마다 isMine
        └── payload/DmEventPayload.java     # {type, data}: MESSAGE_CREATED · READ_UPDATED
```

```
common/websocket/
├── WebSocketConfig.java          # 엔드포인트 "/ws"(SockJS 없음). 서블릿 경로(spring.mvc.servlet.path = /api/v1) 아래라 실제 주소는 /api/v1/ws
│                                 # /app · /user, simple broker(/queue), heartbeat 10초, 등록된 HandshakeInterceptor · ChannelInterceptor 빈을 모아 연결
│                                 # 허용 Origin은 pickong.frontend.base-url(FRONTEND_BASE_URL)을 그대로 읽음 (새 설정 · 환경변수 없음)
├── UserPushRelay.java            # publish(받는 회원 id들, 목적지, payload): 모든 서버로
│                                 # sendLocal(회원 id, 목적지, payload): 이 서버의 세션에만 (보낸 사람의 전송 확인용)
│                                 # — 모듈의 Push 어댑터가 쓰는 유일한 출구
├── RedisUserPushRelay.java       # REDIS_HOST가 있을 때: Redis 채널에 발행 + 구독해서 이 서버의 사용자에게 convertAndSendToUser
├── LocalUserPushRelay.java       # REDIS_HOST가 없을 때: 발행 없이 이 서버의 사용자에게 바로 (서버 1대 전제, 로컬 · 테스트)
├── UserPushRelayConfig.java      # pickong.redis.host(REDIS_HOST)로 둘 중 하나를 고르고, Redis일 때만 연결 · 구독을 만듦
├── StompExceptionHandler.java    # @ControllerAdvice + @MessageExceptionHandler. 요청 오류 → 보낸 세션의 /user/queue/errors
├── StompRequestException.java · StompErrorPayload.java   # 요청 오류(+ clientMessageId)와 그 응답 형식
├── StompSessionRejector.java     # 연결 단위 거절: ERROR 프레임(message = 코드)을 clientOutboundChannel로 보내고 연결 종료
├── ExpiredSessionCloser.java     # 30초마다 Access Token 만료 시각이 지난 연결을 닫음 (받기만 하는 연결 포함)
└── StompPrincipal.java · UserIdHandshakeHandler.java · WebSocketSessionAttributes.java   # Principal = 회원 내부 id
```

- `common`은 `auth`를 import하지 않습니다. 인증 인터셉터는 `auth`가 Spring 타입(`HandshakeInterceptor`, `ChannelInterceptor`) 빈으로 등록하고, `WebSocketConfig`는 그 빈들을 받아 붙이기만 합니다.
- 모듈은 `SimpMessagingTemplate`을 직접 쓰지 않고 `UserPushRelay`만 씁니다. 직접 쓰면 그 서버에 붙은 사용자에게만 가서, 서버가 여러 대일 때 메시지가 빠집니다.
- **한 연결의 프레임은 받은 순서대로 처리합니다**(`setPreserveReceiveOrder(true)`). 빠르게 연달아 보낸 메시지가 뒤바뀌거나 구독보다 보내기가 먼저 처리되지 않게 하려는 것입니다. 이 설정에서는 ChannelInterceptor가 예외를 던지면 Spring이 삼켜 ERROR 프레임이 가지 않으므로([spring-framework#33937](https://github.com/spring-projects/spring-framework/issues/33937)), 인터셉터는 예외 대신 `StompSessionRejector`로 ERROR를 보내고 프레임을 버립니다(`null` 반환).
- Spring Boot의 Redis 자동 설정은 `application.yml`에서 끕니다. 켜 두면 Redis가 없을 때 `/actuator/health`가 DOWN이 됩니다.

#### 5.4.3 연결 인증 · 권한

| 단계 | 위치 | 내용 |
| --- | --- | --- |
| 연결 (`/api/v1/ws` 핸드셰이크) | `common/websocket/WebSocketConfig` | **Origin이 허용 목록(`pickong.frontend.base-url`)에 없으면 거절.** 쿠키로 인증하므로 다른 사이트가 사용자 브라우저로 연결하는 것(CSWSH)을 막습니다. SameSite=Lax 쿠키도 다른 사이트의 핸드셰이크에는 실리지 않지만, 같은 사이트의 다른 하위 도메인까지 막으려고 Origin을 확인합니다 |
| 연결 (`/api/v1/ws` 핸드셰이크) | 보안 필터 체인 + `auth/adapter/in/websocket/WebSocketAuthHandshakeInterceptor` | 핸드셰이크는 REST와 같은 `/api/v1/**` 보안 필터를 거칩니다(비로그인 · 만료 · ACTIVE가 아닌 계정 401, 필수 약관 재동의 필요 403 `TERMS_RECONSENT_REQUIRED`). 그다음 인터셉터가 httpOnly 쿠키의 Access Token을 검증해 Principal을 만듭니다. JS가 토큰을 읽을 수 없으므로 CONNECT 헤더 대신 핸드셰이크 쿠키를 씀. 토큰 만료 시각을 세션 속성에 저장 |
| Principal 이름 | 위와 같음 | **회원 내부 id 문자열.** 아이디(`username`)는 바꿀 수 있어 사용자 목적지 키로 쓰지 않습니다. 응답에는 내부 id 대신 공개 id(`public_id`)와 `username`을 씁니다(8.6) |
| CSRF | — | STOMP CONNECT에 CSRF 토큰을 요구하지 않습니다(Spring Security 메시지 보안 미사용). 위의 Origin 확인과 SameSite 쿠키가 같은 역할을 합니다 |
| 구독 (SUBSCRIBE) | `auth/adapter/in/websocket/StompDestinationGuard` | `/user/queue/**` 외 목적지 구독 거부. 사용자 목적지는 본인에게만 전달되므로 대화방별 구독 권한 검사가 필요 없음 |
| 보내기 (SEND) | `StompDestinationGuard` → `MessageService` | 목적지는 `/app/**`만 허용. 대화방 참여 · 차단 · 첨부 권한은 서비스가 검사 (HTTP와 같은 코드) |
| 토큰 만료 | `StompDestinationGuard` + 세션 만료 확인 | Access Token 만료 시각이 지난 연결은 다음 프레임을 받을 때 STOMP ERROR(`TOKEN_EXPIRED`)를 보내고 닫습니다. 수신만 하는 연결도 만료 시각이 지나면 서버가 닫습니다. 프론트는 `/auth/refresh`로 재발급한 뒤 다시 연결하고 빠진 메시지를 보충합니다(5.4.6). 로그아웃 · 탈퇴 후에도 연결이 남는 시간은 Access Token 수명 이하입니다. 참고: 수명이 15분이라 모든 연결이 15분마다 재연결 → 목록 재조회를 합니다. 동시 접속이 늘어 부하가 되면 재연결 때 다시 맞추는 범위를 줄이거나(열린 대화방만) 연결 수명을 따로 두는 것을 검토합니다 |
| 회원 상태 | 보안 필터 체인 · `StompDestinationGuard` | 핸드셰이크는 HTTP 요청과 같은 계정 상태 확인(`canLogin`)을 거치고, SEND 프레임마다 다시 확인해 ACTIVE가 아니면 ERROR(`ACCOUNT_UNAVAILABLE`) 후 연결을 닫습니다. SUSPENDED · BANNED는 회원 기능을 쓸 수 없습니다(common 5.8) |

#### 5.4.4 보내기 · 전송 확인 · 오류

```
클라이언트                          서버 (어느 인스턴스든)
  │ SEND /app/dm.send                 │
  │ {conversationId, clientMessageId, │
  │  text | attachment}               │
  │──────────────────────────────────▶│ MessageService: 권한 · 규칙 확인 → 대화방 행 잠금 → 저장(tx) → 커밋
  │                                   │ 커밋 후 보낸 사람에게 sendLocal(MESSAGE_CREATED) + publish(참여자 전원)
  │◀── /user/queue/dm ────────────────│  보낸 사람의 다른 탭 · 다른 참여자도 같은 이벤트를 받음
  │    {type:"MESSAGE_CREATED",       │
  │     data:{id, clientMessageId…}}  │
  │  clientMessageId로 "보내는 중" 말풍선을 찾아 확정
```

| 상황 | 처리 |
| --- | --- |
| 전송 확인 | 별도 ACK 프레임이 없습니다. 보낸 사람도 받는 `MESSAGE_CREATED`가 전송 확인이고, 프론트는 `clientMessageId`로 보내는 중인 말풍선과 짝짓습니다. 보낸 사람은 SEND를 처리한 서버에 연결돼 있으므로 **전송 확인은 Redis를 거치지 않고 그 서버에서 바로 보냅니다**(5.4.5) |
| 같은 `clientMessageId`로 다시 옴 (재시도 · 재연결) | 새로 저장하지 않고 기존 메시지로 `MESSAGE_CREATED`를 보낸 사람에게만 다시 보냅니다. `messages`의 UNIQUE(sender_id, client_message_id) 위반도 같은 처리 (8.1 #10) |
| 업무 오류 (권한 없음 · 차단 · 나간 대화방 · 본문 길이 등) | `BusinessException`을 `/user/queue/errors`로 `{status, code, message, clientMessageId}` 형식으로 보냅니다. `status` · `code` · `message`는 HTTP 오류 응답(common 5.2)과 같은 값이고 `ConversationErrorCode`를 그대로 씁니다 |
| 입력 형식 오류 (payload 검증) | 400 `INVALID_INPUT`, 같은 오류 큐 |
| 응답이 오지 않음 | 프론트가 일정 시간(제안: 10초) 뒤 실패로 표시하고, 다시 보낼 때 **같은 `clientMessageId`** 를 씁니다 |
| 전달 시점 | 메시지는 DB 커밋 후에 보냅니다. 커밋 전에 보내면 롤백된 메시지가 상대 화면에 나타날 수 있습니다 |
| 순서 | 같은 대화방의 메시지 순서는 `messages.id` 순서입니다. 프론트는 받은 순서가 아니라 id 순서로 끼워 넣습니다. id는 INSERT 때 정해지고 커밋 순서는 다를 수 있어서, 100번이 101번보다 늦게 커밋되면 `after=101`로 보충한 클라이언트는 100번을 놓칩니다. 그래서 **`MessageService`는 메시지를 INSERT하기 전에 대화방 행을 `SELECT … FOR UPDATE`로 잠가** 같은 대화방 안에서는 id 순서와 커밋 순서를 같게 합니다. 대화방 행은 어차피 마지막 메시지 시각(`updated_at`) 갱신으로 수정하므로 추가 비용이 거의 없습니다. **메시지 시각(`created_at`)은 잠금을 얻은 뒤에 정하고**, 1:1 다시 참여 · 나가기도 같은 행 잠금을 거칩니다. 그래서 id가 큰 메시지가 시각이 더 이르거나, '참여 시각 이후만 보임' 경계에서 실시간으로 받은 메시지가 내역에서 빠지는 일이 없습니다 |

#### 5.4.5 Redis Pub/Sub 서버 간 전달

simple broker는 메모리에 있어서 **그 서버에 연결된 사용자에게만** 보낼 수 있습니다. 서버가 여러 대가 되면 다른 서버에 붙은 참여자에게 메시지가 가지 않으므로 Redis로 모든 서버에 뿌립니다.

```
[서버 A] StompMessagePushAdapter ──커밋 후──▶ UserPushRelay.publish
                                                │ Redis PUBLISH  pickong:ws:user-push
                     ┌──────────────────────────┴──────────────────────────┐
              [서버 A 구독자]                                         [서버 B 구독자]
     convertAndSendToUser(id, "/queue/dm", payload)         convertAndSendToUser(id, "/queue/dm", payload)
     이 서버에 연결된 세션에만 전달 (없으면 버려짐)              이 서버에 연결된 세션에만 전달
```

| 항목 | 결정 |
| --- | --- |
| 채널 | `pickong:ws:user-push` 하나. 내용은 `{ "userIds": ["12", "34"], "destination": "/queue/dm", "payload": { … } }` (JSON) |
| 보내는 서버 자신 | 자기가 발행한 것도 구독해서 받으므로 서버가 1대여도 같은 경로로 동작합니다. 단, **보낸 사람의 `MESSAGE_CREATED`(전송 확인)는 `sendLocal`로 이 서버에서 바로 보냅니다.** Redis 경로로 한 번 더 와도 프론트가 `id`로 중복을 없앱니다 |
| 전달 보장 | Pub/Sub은 그 순간 구독 중인 서버에만 전달하고 저장하지 않습니다. **메시지의 원본은 DB**이고 끊긴 동안 빠진 메시지는 HTTP로 보충하므로(5.4.6) Redis Streams는 쓰지 않습니다 |
| Redis 장애 | 발행 실패는 로그만 남기고 재시도하지 않습니다. 메시지는 이미 커밋됐으므로 보내기는 실패로 돌리지 않습니다. 보낸 사람의 전송 확인은 Redis를 거치지 않으므로 장애 중에도 화면에 '전송됨'으로 남습니다. 다른 참여자는 재연결 · 탭 복귀 때 HTTP로 보충합니다(5.4.6) |
| 설정 | `REDIS_HOST` · `REDIS_PORT`(· 필요하면 `REDIS_PASSWORD`) 환경변수. **Redis는 선택입니다:** `REDIS_HOST`를 정하면 `RedisUserPushRelay`, 정하지 않으면 `LocalUserPushRelay`(서버 안에서만 전달)로 시작합니다. 그래서 `./gradlew bootRun`과 기존 `@SpringBootTest`에는 Redis가 필요 없고, 공통 `TestcontainersConfiguration`에도 넣지 않습니다. Redis 중계는 전용 통합 테스트에서만 Testcontainers Redis를 띄웁니다. Redis를 쓰지 않을 때는 Redis 연결 · 상태 확인(health)도 켜지 않아 `/actuator/health`가 DOWN이 되지 않습니다. 운영(compose.prod)은 서버 대수와 관계없이 `redis:7-alpine`을 켜고, 로컬 compose에도 넣어 두되 쓰는지는 `REDIS_HOST`로 정합니다. `backend/README.md` 로컬 실행 안내는 구현 PR에서 함께 고칩니다 |
| 바뀌는 범위 | 다른 브로커로 바꾸더라도 `common/websocket`만 고칩니다. 모듈의 Push 어댑터는 `UserPushRelay`만 압니다 |

#### 5.4.6 끊김 복구

WebSocket은 끊긴 동안의 이벤트를 다시 보내 주지 않습니다. 프론트는 아래 시점에 HTTP로 상태를 다시 맞춥니다.

| 시점 | 다시 불러오는 것 |
| --- | --- |
| (재)연결 직후 | 대화 목록(`GET /conversations`) · 안 읽은 수. 열려 있는 대화방은 `GET /conversations/{id}/messages?after={화면의 마지막 메시지 id}` |
| 탭이 다시 보일 때 (`visibilitychange`) | 위와 같음. 연결이 살아 있어도 Redis 발행이 실패했을 수 있으므로 |
| 대화방 진입 | 첫 페이지 (`cursor` 없이) |

- `after`는 그 id보다 큰 메시지를 오래된 순으로 돌려줍니다(최대 `size`개). `cursor`(이전 내역)와 함께 쓰지 않습니다.
- **`after`로 받을 때 `nextCursor`는 다음 요청의 `after` 값입니다**(이번에 받은 것 중 가장 새 id). 더 오래된 방향인 `cursor` 응답의 `nextCursor`(가장 오래된 id)와 방향이 반대입니다. `nextCursor`가 null이 될 때까지 그 값을 다시 `after`로 보내면 빠진 메시지를 모두 받습니다.
- 받은 이벤트와 보충한 메시지가 겹칠 수 있으므로 프론트는 메시지 `id`로 중복을 없앱니다.

---

## 6. 모듈 간 의존 · 이벤트 · 트랜잭션

### 유료 API 사용량

`V202612071823__create_api_usage.sql`이 호출 정책, 월·일별 집계와 알림 이력을 생성합니다.

Gemini 장소 추출과 카카오 도보 HTTP 요청만 집계합니다. 어댑터에서 재전송할 때마다 새 호출로 기록하며, 호출 경로에 진입하지 않는 캐시 적중·키 미설정·기존 카카오 일일 제한은 집계에서 제외합니다. 관리자가 보는 수치는 호출 시도 횟수입니다.

서울 시간 기준 월·일 키를 사용합니다. 호출 어댑터가 실행 직전에 `PaidApiMeter`를 호출하면 독립 트랜잭션이 API 정책을 잠그고 차단 여부를 판단합니다. 허용된 호출만 같은 트랜잭션에서 월간·일간 집계를 증가시킵니다. HTTP 또는 응답 오류는 호출을 보낸 월에 실패 건으로 따로 기록합니다. 정책 변경은 같은 정책 잠금을 거치고 실제 관리자 ID와 변경 전후 값을 `ADMIN_API_USAGE_LIMIT_CHANGE`로 기록합니다.

호출 집계·한도 변경 트랜잭션이 80%·100% 알림 발송 대기 행을 API·월·임계값별 한 건씩 저장합니다. 별도 작업이 `FOR UPDATE SKIP LOCKED`로 대기 행을 잠그고 다음 시도를 1분 뒤로 미룬 뒤 커밋합니다. Discord 호출은 그 트랜잭션 밖에서 하고, 수락한 뒤에만 짧은 트랜잭션으로 성공을 기록합니다. 전송이 실패한 행은 미룬 시각 뒤에 다시 시도합니다. `DISCORD_WEBHOOK_URL`이 없으면 발송을 건너뜁니다. Discord가 요청을 수락한 뒤 성공 기록 전에 장애가 나면 재시도에서 알림이 중복될 수 있습니다. 성공이 기록된 행은 다시 발송하지 않습니다.

`placeimport`와 `route`는 `monitoring`의 호출 예약 입력 포트를 사용합니다. `monitoring`은 `admin`의 권한·감사 입력 포트를 사용하며, 관리자의 잠금은 admin 모듈에서 담당합니다.

### 6.1 다른 모듈 참조 기준

| 대상 | 허용 | 위치 |
| --- | --- | --- |
| 다른 모듈의 **domain 모델 · vo · policy** | ❌ 금지 | 공유 커널(`common/domain`)만 예외 |
| 다른 모듈의 **in-port + application/dto** | ✅ application service에서 | "공개 API". 결과가 지금 필요할 때 |
| 다른 모듈의 **domain/event** | ✅ `adapter/in/event` 리스너에서 | domain · service는 다른 모듈 이벤트를 import하지 않음 |
| 다른 모듈의 **out-port 구현** | ⚠️ 지정된 SPI만 | `payment.PaymentPurposeHandler` ← `collection/adapter/in/payment` |
| 다른 모듈의 **JPA Repository · Entity · Adapter · Service** | ❌ 금지 | ArchUnit으로 검사 |
| 다른 모듈 **테이블 쓰기** | ❌ 금지 | 2.3의 포트로 요청 |
| 다른 모듈 **테이블 읽기 JOIN** | ⚠️ 조회 어댑터(`*QueryAdapter`)의 SQL에서만 | 아래 |

**조회용 JOIN 예외:** 피드 카드 한 장에 작성자 · 장소 · `likedByMe` · `savedByMe`가 필요합니다. 모듈마다 in-port를 호출하면 N+1이 되므로, `*QueryAdapter`는 **읽기 전용 SQL로 다른 모듈 테이블을 JOIN할 수 있습니다.**
- 다른 모듈의 JPA 엔티티 · Repository는 쓰지 않고 SQL만 씁니다.
- 다른 모듈 테이블을 JOIN하는 SQL은 `adapter/out/persistence/query/` 아래에 모아서, 테이블을 바꿀 때 `grep`으로 찾을 수 있게 합니다.
- 공개 범위 · 차단 · soft delete 조건은 JOIN 쿼리에서도 빠뜨리지 않습니다 (통합 테스트 필수, 7.2).

피드 사진은 새로 연결하는 ID에 대해 미디어의 소유자·용도·확정 상태를 검증합니다. 수정 요청에서 이미 해당 글에 연결된 ID를 유지하는 경우 기존 참조의 상태를 재검증하지 않습니다. 요청 내 중복 ID와 신규 사진의 다른 글 점유는 계속 차단합니다.

> **방문 기록 (#428)**
> - 하루에 브라우저와 회원 조합마다 한 줄. 날짜는 한국 시간. 저장하는 것은 브라우저의 임의 값, 회원 id, 유입 출처 이름뿐이고 **IP와 기기 정보는 저장하지 않습니다.**
> - 방문자 수는 `visitor_id`, 활성 회원 수는 `user_id`를 중복 없이 셉니다.
> - `GET /admin/stats`는 일별 방문, 가입, 게시물(14일)과 최근 7일 활성 회원, 오늘 회원 방문, 전체 공개 게시물, 장소 태그 게시물, 유입 출처 상위 5개도 줍니다.
> - `GET /admin/stats/inflow`와 `GET /admin/stats/retention`의 계산 기준은 common 5.25입니다.
> - 회원 익명화 때 `user_id`를 지우고 `visitor_id`를 새 값으로 바꿉니다. 400일이 지난 행은 매일 지웁니다.
> - 공개 API라 호출 횟수 제한이 없습니다. 값을 부풀릴 수 있으니 통계는 참고용입니다.
> - **배포 전 필요:** 개인정보 처리방침의 수집 항목에 서비스 이용 기록을 추가해야 합니다.

> **서버 상태 알림**
> - 1분마다 DB, Redis, 사진 저장소를 확인해 2번 연속 실패하면 Discord로 알리고, 돌아오면 한 번 더 알립니다.
> - `DISCORD_WEBHOOK_URL`이 없으면 알림을 끕니다. 배포 설정에도 이 변수를 넘겨야 합니다.
> - 서버가 통째로 멈추면 알림을 못 보내므로 외부 감시가 따로 필요합니다.
> - 같은 응답의 `app`, `traffic`, `jobs`는 [common 5.27](common_blueprint.md#527-관리자-운영-상태-472)입니다. 결제 모드는 `TossKeyPolicy`만 보고, 시크릿 값은 넣지 않습니다. 요청 수와 작업 실행 기록은 이 프로세스 메모리라 다시 시작하면 비웁니다.

### 6.2 모듈 의존 그래프 (허용 목록)

화살표는 "왼쪽이 오른쪽의 공개 API를 사용"입니다. 이벤트 구독도 의존으로 칩니다.

```
notification ──▶ user, social, feed, collection, creator, conversation, plan   (이벤트 구독, 수신 설정 확인)
analytics    ──▶ user, media   (탈퇴 이벤트 구독, 인기 게시물 사진의 서명 주소)
moderation   ──▶ user, feed, collection, conversation, admin, media   (신고 증거 사진 서명 주소, #362)
settlement   ──▶ creator, collection, admin
collection   ──▶ user, social, place, savedplace, media, creator, payment
creator      ──▶ user, admin
plan         ──▶ user, social, place, savedplace, route
placeimport  ──▶ place, savedplace, monitoring
conversation ──▶ user, social, media, place, feed
feed         ──▶ user, social, place, media
savedplace   ──▶ user, social, place, media   (저장 장소 사진 연결 확인 · 서명 주소, #292)
route        ──▶ place, monitoring
monitoring   ──▶ admin
monitoring   ──▶ auth    (Refresh Token 재사용 이벤트 구독만, #540)
inquiry      ──▶ user, admin   (탈퇴 이벤트 구독: 문의 내용 삭제, 관리자 작업 기록 UseCase, VOC 집계에서 admins 이름 JOIN)
place        ──▶ media, admin, user   (공개 권한·감사 UseCase, 탈퇴 이벤트 구독: 핀 색 설정 정리)
media        ──▶ admin           (공개 권한 UseCase)
user         ──▶ media           (프로필 사진 연결 확인 · 공개 주소, #459)
social       ──▶ user
auth         ──▶ user, terms
monitoring   ──▶ payment   (운영 상태의 결제 모드. 키 값은 TossKeyPolicy 밖으로 나가지 않음)
terms · payment · admin   (다른 모듈에 의존하지 않음)
common       ◀── 모든 모듈 (common은 어떤 모듈에도 의존하지 않음)
```

회원 상세는 savedplace의 `MemberPlaceDetailService`가 place의 공개 조회와 본인 저장 행을 같은 읽기 스냅샷에서 조합합니다. place는 savedplace를 참조하지 않습니다. 관리자 권한은 admin 애플리케이션 서비스가 `AdminAccountPort`를 사용하며, 영속 어댑터는 이 out-port만 구현합니다.

이 목록은 `ArchitectureTest`에 그대로 코드로 둡니다 (7.1). **새 화살표가 필요하면 이 문서와 테스트를 같은 PR에서 고치고**, 리뷰에서 순환 여부를 확인합니다.

### 6.3 동기 호출과 이벤트 선택 기준

| 조건 | 선택 |
| --- | --- |
| 결과가 지금 필요함 (검증, 금액, 권한) | **동기 in-port 호출** |
| 두 변경이 함께 성공·실패해야 함 (결제 승인 + 구매 생성) | **동기 호출, 같은 트랜잭션** (상위 모듈 방향이면 in-port, 하위 → 상위면 SPI) |
| 하위 모듈이 상위 모듈의 데이터를 같은 트랜잭션에서 정리해야 함 | **동기 이벤트** (`@EventListener`) — 예: 저장 장소 삭제 → 컬렉션 구성 장소 제거 |
| 일이 끝난 뒤 알리기만 함, 실패해도 원래 작업은 유효 | **커밋 후 이벤트** (`@TransactionalEventListener(AFTER_COMMIT)`) — 알림 |
| 오래 걸리는 작업을 응답과 분리 | **커밋 후 이벤트 + `@Async`** + DB 상태 기반 복구 스케줄러 — 링크 추출, 이미지 처리 |
| 외부 시스템에 정확히 한 번 전달해야 함 | 지금은 해당 없음. 생기면 Transactional Outbox 도입 |

### 6.4 이벤트 목록

| 이벤트 | 소유(발행) | 발행 시점 | 구독 | 방식 |
| --- | --- | --- | --- | --- |
| `UserWithdrawnEvent` | user | 익명화 저장 직전 (30일 뒤 예약 작업) | auth (소셜 연결 · 토큰 삭제), feed (게시물 삭제), 회원 개인 데이터를 가진 모듈 (삭제) | **동기, 같은 트랜잭션** (하나라도 실패하면 익명화도 되돌아가 다음 날 다시 처리) |
| `UserStatusChangedEvent` | user | 정지 · 영구 정지 · 해제 저장 후 | auth (기간·영구 정지 시 전체 Refresh Token 폐기), notification | 커밋 후 |
| `UserFollowedEvent` | social | 팔로우 저장 후 | notification | 커밋 후 (#319 구현) |
| `FeedLikedEvent`, `CommentCreatedEvent`, `CommentLikedEvent` | feed | 저장 후 | notification | 커밋 후 (#319 구현). 댓글 이벤트에 답글이면 원래 댓글 작성자 id |
| `SavedPlaceDeletingEvent` | savedplace | **삭제 직전** (FK 때문에 구성 장소를 먼저 지움) | collection | 동기, 같은 트랜잭션 |
| `PlanDateChangedEvent` | plan | 일정 날짜를 바꿔 저장한 뒤 (#495) | notification (그 일정의 일정 알림 삭제 → 새 날짜에 다시 알림) | 동기, 같은 트랜잭션 (지우지 못하면 날짜 변경도 되돌아감) |
| `CustomPlaceDeletingEvent` | place | 직접 등록한 장소 **소프트 삭제 직전** (#508) | feed (게시물 장소 연결 해제: `feed_places` 삭제, 사진 · 텍스트 항목 `place_id` NULL), plan (일정에서 빼고 순서 다시 매김) | 동기, 같은 트랜잭션 |
| `SavedPlaceCollectionsChangedEvent` | savedplace | 저장 · 수정 직후 (요청에 컬렉션 필드가 있을 때) | collection | 동기, 같은 트랜잭션. 컬렉션 소유자 검증 실패면 저장도 롤백 (8.1 #13) |
| `LinkedPurchaseRefunded` | collection | 정산 연결 구매 회수 | settlement | 동기 · 같은 트랜잭션 |
| `CreatorApprovedEvent`, `CreatorRejectedEvent` | creator | 상태 변경 후 | notification | 커밋 후 |
| `CreatorSuspendedEvent` | creator | 박탈 후 | collection (정책 미정), notification | 커밋 후 |
| `MessageSentEvent` | conversation | 회원이 보낸 메시지 저장 후 (받을 사람이 있을 때) | notification (푸시만, 알림 목록에는 넣지 않음) | 커밋 후 + 푸시 스레드 (#383 구현) |
| `NotificationCreatedEvent` | notification | 앱 안 알림을 새로 저장한 뒤 | notification 자신 (푸시) | 커밋 후 + 푸시 스레드 (#383) |
| `RefreshTokenReuseObservedEvent` | auth | 재사용으로 세션을 폐기하거나 유예로 재발급한 뒤 (#540). 결과 · 원인 · 폐기 후 경과 초 · 발생 시각만, 회원 id · 토큰 없음 | monitoring (일별 집계 `refresh_reuse_days`) | 커밋 후 + 새 트랜잭션. 세션 폐기는 401을 던져도 `noRollbackFor`라 커밋돼 나감. 집계 실패는 로그만 |
| `ImportJobRequestedEvent` | placeimport | 작업 저장 후 | placeimport 자신 | 커밋 후 + `@Async` |
| `MediaUploadedEvent` | media | 업로드 확인 후 | media 자신 | 커밋 후 + `@Async` |

- **이벤트 클래스는 발행 모듈의 `domain/event`에 있고, 발행 모듈이 소유합니다.** 필드를 바꾸면 구독 모듈이 영향을 받으므로 공개 API와 같은 리뷰 대상입니다.
- 이벤트에는 **id와 화면에 필요한 최소 값**만 넣습니다 (엔티티 · JPA 객체 금지).
- 발행은 application service가 상태를 저장한 직후 `ApplicationEventPublisher`로 합니다. domain은 이벤트 객체만 만들고 Spring을 모릅니다.
- 커밋 후 이벤트는 서버가 중단되면 유실될 수 있습니다. 그래서 **유실되면 안 되는 일은 이벤트에 맡기지 않거나**(결제), **DB 상태로 복구 가능하게** 만듭니다(링크 추출 · 이미지 처리).

### 6.5 트랜잭션 경계

| 규칙 | 내용 |
| --- | --- |
| 기본 | **유스케이스 하나 = 트랜잭션 하나.** `@Transactional`은 application service에만. 조회는 `readOnly = true` |
| 다른 모듈 in-port 호출 | 호출한 쪽 트랜잭션에 참여 (`REQUIRED`). 호출받는 쪽은 `REQUIRES_NEW`를 쓰지 않음 |
| 관리자 작업 기록 | 업무 변경과 같은 트랜잭션 (기록 없는 변경이 생기지 않게) |
| 외부 호출 | PG · LLM · 웹 수집 · 길찾기 · 메일은 **트랜잭션 밖**. 앞뒤 상태를 나눠 저장 (5.2.4, 5.3.3) |
| 배치 | 처리 단위(크리에이터 한 명, 작업 한 단계)마다 트랜잭션 |
| 잠금 | 돈과 권한이 걸린 행(`payments`, `collection_purchases`)은 `SELECT … FOR UPDATE`. 결제 상태 전이는 `order_id` 행 잠금과 현재 상태·보상 기록 재확인으로 이중 처리를 막습니다. ERD에 version 컬럼이 없어 낙관적 잠금은 쓰지 않음 |
| 순서 변경 | `UNIQUE(plan_id, position)` 등은 일괄 재배치 중간에 위반됩니다. 제약을 `DEFERRABLE INITIALLY DEFERRED`로 만들거나 두 단계 갱신 (8.4 #4) |

### 6.6 순환 의존 방지

1. 의존 허용 목록(6.2)을 ArchUnit 테스트로 강제합니다. 목록에 없는 의존은 빌드 실패입니다.
2. 하위 모듈이 상위 모듈을 불러야 하면, 순서대로 검토합니다.
   - 정말 필요한가? (조회라면 상위 모듈이 하위 모듈 데이터를 가져가면 되는 경우가 많음)
   - 알리기만 하면 되는가? → 이벤트
   - 같은 트랜잭션 결과가 필요한가? → 하위 모듈이 SPI(out-port)를 정의하고 상위 모듈이 구현
3. 그래도 양쪽이 서로 필요하면 **모듈 경계가 잘못된 것**입니다. 두 모듈을 합치거나 세 번째 모듈로 나눕니다 (`settlement`를 `creator`에서 뺀 이유).

---

## 7. ArchUnit 검증 규칙 · 테스트 책임

### 7.1 ArchUnit 규칙

| # | 규칙 | 검사 내용 |
| --- | --- | --- |
| 1 | domain 순수성 | `..domain..`은 `org.springframework..`, `jakarta.persistence..`, `org.hibernate..`, `com.fasterxml.jackson..`, `..application..`, `..adapter..`에 의존하지 않음 |
| 2 | domain 모듈 격리 | 모듈 A의 domain은 자기 모듈 domain과 `common.domain`, `java..`만 사용 |
| 3 | application 격리 | `..application..`은 `..adapter..`, `jakarta.persistence..`, `org.springframework.web..`, `org.springframework.data..`에 의존하지 않음 (`@Transactional`, `ApplicationEventPublisher`는 허용) |
| 4 | 입력 어댑터는 in-port만 | `..adapter.in..`은 `..application.service..`, `..application.port.out..`, `..adapter.out..`에 의존하지 않음 |
| 5 | 포트는 인터페이스 | `..application.port.in..`, `..application.port.out..`의 클래스는 interface |
| 6 | 서비스는 in-port 구현 | `@Service` 이면서 `..application.service..`에 있는 클래스는 같은 모듈 `port.in` 인터페이스를 하나 이상 구현 (단계 클래스 `*Steps`는 예외 목록) |
| 7 | 어댑터는 out-port 구현 | `..adapter.out..`의 `*Adapter`는 같은 모듈 `port.out` 인터페이스를 하나 이상 구현 |
| 8 | JPA 위치 | `@Entity`는 `..adapter.out.persistence.entity..`에만, Spring Data `Repository`는 `..adapter.out.persistence.repository..`에만 |
| 9 | Repository 접근 | Spring Data `Repository`는 **같은 모듈**의 `..adapter.out.persistence..`에서만 접근 |
| 10 | 웹 위치 | `@RestController`는 `..adapter.in.web..`에만, `@MessageMapping`은 `..adapter.in.websocket..`에만, `@Scheduled`는 `..adapter.in.scheduler..`에만 |
| 11 | 모듈 공개 API | 다른 모듈 접근은 `application.port.in..`, `application.dto..`, `domain.event..`만. SPI 예외는 테스트에 명시 |
| 12 | 의존 허용 목록 | 6.2 그래프에 없는 모듈 의존 금지 |
| 13 | 순환 금지 | `slices().matching("com.pickong.(*)..").should().beFreeOfCycles()` |
| 14 | common 독립 | `com.pickong.common..`은 다른 모듈 패키지에 의존하지 않음 |

```java
@AnalyzeClasses(packages = "com.pickong", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domain은_인프라를_모른다 = noClasses()
            .that().resideInAPackage("com.pickong.*.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "jakarta.persistence..", "org.hibernate..",
                    "com.fasterxml.jackson..", "..application..", "..adapter..");

    @ArchTest
    static final ArchRule 입력_어댑터는_in_port만_호출한다 = noClasses()
            .that().resideInAPackage("..adapter.in..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..application.service..", "..application.port.out..", "..adapter.out..");

    @ArchTest
    static final ArchRule 모듈_간_순환이_없다 = slices()
            .matching("com.pickong.(*)..").should().beFreeOfCycles();

    /** 6.2와 같은 내용. 바꾸면 문서도 함께 수정 */
    static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            entry("feed", Set.of("user", "social", "place", "media")),
            entry("collection", Set.of("user", "social", "place", "savedplace", "media", "creator", "payment"))
            /* … */);

    @ArchTest
    static final ArchRule 허용된_모듈에만_공개_API로_의존한다 = classes()
            .that().resideInAPackage("com.pickong..")
            .should(ModuleRules.dependOnlyOnAllowedModulesThroughPublicApi(ALLOWED,
                    /* SPI 예외 */ Set.of("com.pickong.payment.application.port.out.PaymentPurposeHandler")));
}
```

`ModuleRules`는 의존 대상의 모듈 이름(패키지 두 번째 단어)과 하위 패키지를 확인하는 커스텀 `ArchCondition` 하나입니다 (`test/.../support/arch/`).

### 7.2 테스트 책임

| 종류 | 대상 | 도구 · 방식 | 검증하는 것 | 검증하지 않는 것 |
| --- | --- | --- | --- | --- |
| **Domain 단위** | `domain/model`, `vo`, `policy` | JUnit만 (Spring 없음, ms 단위) | 상태 전이, 가격 · 수수료 · 정산 계산, 환불 판정, 순서 최적화, 충돌 검증, 일치도 | DB, 트랜잭션 |
| **Application** | `application/service` | **Fake Port**(메모리 구현, `test/support/fake/`) + 고정 `Clock` | 유스케이스 흐름, 권한 확인, 어떤 포트를 어떤 순서로 부르는지, 실패 시 상태 | SQL, JSON 형식 |
| **Persistence 통합** | `*PersistenceAdapter`, `*QueryAdapter` | Testcontainers `postgis/postgis:16-*` + Flyway 전체 적용 | 매핑, 조회 쿼리, 공개 범위 · 차단 · soft delete 필터, UNIQUE · CHECK 제약, 잠금 · 조건부 UPDATE, PostGIS 범위 조회 | 업무 규칙 |
| **API 통합** | HTTP · STOMP 전체 경로 | `@SpringBootTest` + MockMvc / `WebSocketStompClient` + Testcontainers(PostGIS, Redis는 중계 테스트만), 외부 Port는 테스트 어댑터 | 인증 쿠키, 오류 응답 형식, 경로 · 요청 검증, 권한별 응답, 결제 · 환불 · 정산 같은 핵심 시나리오, STOMP 핸드셰이크 거절(Origin · 쿠키) · 보내기 → 다른 참여자 수신 · 오류 큐 | 모든 분기 (그건 Application 테스트) |
| **아키텍처** | 전체 | ArchUnit | 7.1 | |

- Fake를 Mock보다 먼저 씁니다. Mock은 호출 순서에 묶여서 리팩터링할 때 테스트가 함께 깨집니다. 외부 API 오류처럼 만들기 어려운 상황만 Mock을 씁니다.
- 외부 어댑터(PG, LLM, 지도)는 계약 테스트를 따로 두고 CI 기본 실행에서는 제외합니다 (실제 키 필요).

---

## 8. ERD / API 불일치와 미결정 사항

> **스키마는 바꾸지 않았습니다.** 아래 "제안"은 결정을 돕기 위한 선택지이며, 확정되면 ERD · 명세서 · 이 문서를 함께 고칩니다.
> 영향 모듈을 구현하기 전에 정해야 하는 항목은 ★로 표시했습니다.

### 8.1 API 구현에 필요한 데이터가 없음

| # | 내용 | 영향 | 제안 |
| --- | --- | --- | --- |
| 1 ★ | **일정 공개 범위:** `PUT /plans/{planId}`(공개범위), `GET /users/{username}/plans`(공개 일정), 상세 "공개 일정 포함"이 있는데 `plans`에 `visibility`가 없음. 프론트는 "일정은 본인만"으로 구현됨 (8.5 #1) | plan | **결정 (#342):** (b) 일정은 본인만. 공개 API는 만들지 않고 남의 일정은 404 |
| 2 ★ | **일정 체류 시간:** 일정 장소 수정 API에 "체류시간", 충돌 검증에 체류 시간이 필요한데 `plan_items`에 컬럼 없음 | plan | 프론트 9.3이 체류 시간 · 시간표를 없앴고 충돌 검증은 보류(common A.7)라 지금은 필요 없음 (#342). 다시 넣으면 (a) `plan_items.stay_minutes` (b) 카테고리별 기본값 (c) 이동 시간만 검증 중에서 고름 |
| 3 ★ | **지도 공개 범위:** `GET /users/{username}/saved-places`(다른 사용자의 공개 지도)는 미완료(구현 대상)인데, 공개 여부를 정하는 지도 공개 범위 API는 보류이고 컬럼도 없음 | savedplace, user | **폐기 (#147 · #299 닫음).** 내 저장 장소를 다른 회원의 지도에 보여 주는 기능은 하지 않는다. 회원 지도의 표시 범위는 **지도 표시 범위(#300, `user_settings.map_scope` V50)** 로 구현: `MINE_AND_FEED`(기본, 내 장소 + 내가 볼 수 있는 게시물의 장소) · `ALL`(+ SYSTEM 장소) · `MINE_ONLY`(내 장소만). 공개 지도에 장소를 올리는 길은 제보뿐 |
| 4 | **저장 장소 개인 사진:** 프론트 · mock은 `/me/places/{placeId}/photos`를 씀. ERD에 `saved_place_photos`(2026-11-20)가 추가됐지만 마이그레이션은 없음 | savedplace | **해결 (#292).** V48에서 ERD대로 `saved_place_photos(saved_place_id, media_id, position)`. UNIQUE(saved_place_id, position), UNIQUE(media_id). 경로는 `/saved-places/{savedPlaceId}/photos`. 프론트 · mock도 #301에서 이 경로로 바꾸고 예전 `/me/places/{placeId}/photos`를 없앰 |
| 5 | ~~AI 추출 결과(후보 목록) 저장 위치 없음. 재시도 횟수 · 다음 재시도 시각도 없음~~ | placeimport | **결정 (#333, V53):** (b) `import_jobs.result JSONB`에 `{"candidates": [...]}`. 이미 저장한 장소 여부는 저장하지 않고 조회할 때 계산. 재시도는 메모리 안 1번만이라 `retry_count` 컬럼은 두지 않음 (5.3.3) |
| 6 | 컬렉션 장소 수정 API(`PUT …/items/{itemId}`)가 있는데 `collection_places`에 바꿀 컬럼이 순서뿐 | collection | 장소별 크리에이터 설명이 필요하면 `note` 컬럼, 아니면 API 삭제 |
| 7 | 저장 장소 개인 태그: 이전에는 보류였지만 ERD에 `saved_place_tags`(2026-11-20)가 추가됐고, 프론트 · mock은 `/me/places/{placeId}/tags`를 씀 | savedplace | 메모는 `PATCH /saved-places`의 `memo`. 태그는 ERD대로 구현(달거나 지울 때 `place_tags.count`, `user_tag_stats.score` 갱신). 태그 테이블(`tags` 등) 마이그레이션 필요 |
| 8 ★ | **관리자와 회원 인증 분리.** `refresh_tokens.user_id`는 회원만 가리킴 | admin, auth | 관리자 전용 단일 인스턴스 세션 사용. 공유 세션과 계정 프로비저닝은 별도 협의 |
| 9 | **비밀번호 재설정 토큰** 저장 위치 없음 | auth | 테이블(해시 · 만료 · 사용 시각) 또는 만료 있는 캐시 |
| 10 | DM 재전송 중복 방지 키 없음 (재연결 시 같은 메시지 두 번 저장) | conversation | **결정 (2026-11-27):** `messages.client_message_id UUID NOT NULL` + UNIQUE(sender_id, client_message_id). 같은 키로 다시 오면 저장하지 않고 기존 메시지로 전송 확인 (5.4.4). V23에 추가함 |
| 11 | DM 안 읽은 대화 수(프론트 하단바 배지, mock `GET /conversations/unread-count`)가 명세에 없음 | conversation | **구현 (#188):** `GET /conversations/unread-count` → `{ count }`. mock과 같이 안 읽은 **메시지** 수의 합 (`last_read_message_id`로 계산) |
| 12 | **저장 출처 컬렉션:** ERD의 `saved_places.source_collection_id`(FK → collections)는 `collections` 마이그레이션이 없어 만들지 못했음. 출처 문구(`source_label`) · 원본 URL(`source_url`) · 게시물(`source_feed_id`)은 ERD에 있어 해결됨 | savedplace, collection | **해결 (#145).** V22에서 컬럼 · FK · CHECK 추가, 저장 API가 컬렉션 공개 id를 내부 id로 바꿔 저장 |
| 13 | **저장하면서 컬렉션에 담기:** 프론트 · mock은 `POST /saved-places`의 `collectionIds`와 `PATCH /saved-places`의 `add/set/removeCollectionIds`로 컬렉션 구성까지 한 번에 바꿈. `collection_places`는 collection 모듈 소유라 savedplace가 직접 쓰거나 collection의 UseCase를 부르면 `savedplace → collection` 화살표가 생겨, 이미 있는 `collection → savedplace`와 서로 의존하게 됨(6.2 비순환 원칙). DB 관계(`collection_places`가 `collections` · `saved_places`를 FK로 잇는 다대다)에는 문제가 없음 | savedplace, collection | **결정: 이벤트 방식 (2026-11-26).** savedplace가 저장 · 수정 직후 같은 트랜잭션에서 `SavedPlaceCollectionsChangedEvent`를 발행하고, collection의 리스너가 `collection_places`를 쓰며 컬렉션 소유자를 검증함(실패하면 함께 롤백). 삭제의 `SavedPlaceDeletingEvent`와 같은 방식이고, 코드 의존은 `collection → savedplace` 한 방향뿐. `collections` · `collection_places`는 V19로 생겼으므로 리스너를 구현할 수 있음. 구현 전에는 값이 있으면 400 `COLLECTION_LINK_NOT_SUPPORTED`(빈 목록은 받음) |
| 12 | 개인 크리에이터 · 사업자 구분 없음 → 원천징수 3.3% "개인만" 적용 불가 | settlement, creator | `creators.business_type` 또는 정산 계좌에 사업자 정보 |
| 13 | 일정 날씨: `plans.region`은 자유 텍스트라 좌표가 없음 | plan | 일정 장소들의 좌표(첫 장소 또는 중심점) 사용 — 스키마 변경 없이 가능 |

### 8.2 ERD에는 있지만 API에서 쓰지 않는 데이터

| # | 데이터 | 확인할 것 |
| --- | --- | --- |
| 1 | `place_business_hours`, `place_hours_exceptions`, `places.hours_source`, `hours_verified_at` | 관리자 지도는 SYSTEM 장소의 두 영업시간 테이블을 채웁니다. 외부 출처와 검증 시각, 현재 영업 상태 계산은 별도 정책입니다. |
| 2 | `place_external_refs.last_synced_at` | 외부 장소 정보 동기화 작업 필요 여부 |
| 3 | `creator_grades` | 등급 조회·생성·수수료 수정과 승인 시 `일반`(0.30, 임시) 연결은 구현. 기존 등급 없는 크리에이터는 자동으로 채우지 않음 |
| 4 | 정산 계좌 실명 확인 | `payout_accounts`에 인증 시각은 없음. 예금주 실명·1원 인증은 미구현 |
| 5 | `creator_settlements` PAID · `paid_at` | 지급 완료 처리 API 없음 |
| 6 | `user_sanctions` WARNING · 사유 | 회원이 자기 제재 내역을 보는 API 없음 |
| 7 | `import_extraction_runs.corrected_count`, `saved_count` | 일괄 저장은 `POST /saved-places`(`source.type = LINK_IMPORT`)로 하고 `saved_places`에는 원문 URL(`source_url`)만 남음. 작업 id가 없어 어느 작업의 결과인지 알 수 없음 |
| 8 | `import_extraction_runs.job_id` NULL 허용 | **결정 (#333):** `import_job_id`는 NULL 허용 + `ON DELETE SET NULL`. 끝난 작업을 30일 뒤 지워도 비용 · 프롬프트 비교용 실행 기록은 남깁니다 |
| 9 | `users.name`, `phone_number` | 어느 API에서 받는지, 필요한 개인정보인지 |
| 10 | `refresh_tokens.user_agent`, `ip_address` | 로그인 기기 목록 API를 만들지 (없으면 감사용) |
| 11 | ~~`admins.last_login_at`~~ | #502에서 추가. 로그인 성공 때 기록하고 관리자 계정 목록에 보여 줍니다 |
| 12 | ~~`notifications.detail`, `link`~~ | 해결(#319): 컬럼을 만들지 않고 프론트가 `type` · 대상으로 문구 · 링크를 만듦 (common 5.16) |

### 8.3 도메인 책임이 불분명한 데이터

| # | 데이터 | 현재 결정 | 남은 문제 |
| --- | --- | --- | --- |
| 1 | `users.password_hash`, `email` | 저장은 user, 해시 생성 · 검증은 auth | — |
| 2 | `collection_places.owner_id`, `place_id` (저장 장소에서 복사한 값, 복합 FK) | collection 소유 | 저장 장소의 장소가 바뀌는 경우가 있는지 |
| 3 | 프로필 방문 지도(`/users/{username}/places`)의 기준 | **결정 (#360):** feed (게시물에 연결한 장소, 프론트 부록 A.1 기준). 저장 장소(`saved_places`)의 VISITED와는 별개 | — |
| 4 | `payments.target_id` | payment 소유, 컬렉션 내부 ID | 결제 목적별 해석은 SPI가 담당 |
| 5 | `reports.target_type/target_id`, `notifications.target_*` | 다형 참조 (FK 없음) | 대상 삭제 시 처리 (신고는 스냅샷이 있어 유지) |
| 6 | `places.visibility`, `owner_id` (직접 추가 장소) | place | **결정 (#312):** 내 장소(CUSTOM)는 항상 `PRIVATE`로 만들고 회원이 공개 범위를 고르지 않는다(만들기 · 수정 모두). 공개 지도에 올리는 길은 제보(승인되면 별도 SYSTEM 장소 생성)뿐이다. **게시물에 올리면 그 장소는 게시물의 공개 범위(PUBLIC · FOLLOWERS · PRIVATE, 차단 · 삭제 · 숨김 포함)를 따라 보인다.** **남이 그 장소를 내 지도에 저장하면 원본을 가리키지 않고, 저장한 회원 소유의 CUSTOM · PRIVATE 복제본(`places.copied_from_place_id` = 원본)을 만들어 저장한다(#509).** 그래서 원래 게시물 · 원래 장소가 지워지거나 볼 수 없게 돼도 가져온 장소는 남고, 원래 주인이 장소를 지워도(#508) 남이 저장한 장소는 따로 처리하지 않아도 유지된다. 회원 · 원본마다 살아 있는 복제본은 하나(`uk_places_owner_copied_from`)라 다시 가져오면 같은 복제본을 쓴다. 이 변경 전에 원본을 그대로 저장한 행은 `V202612072000`이 회원별 복제본으로 옮겼다(작성자 본인 · SYSTEM · 지워진 원본은 제외, 판매 버전 스냅샷은 그대로). 신규 공개 장소(관리자 등록 · 제보 승인)는 SYSTEM · PUBLIC으로 생성한다. 기존 승인 데이터는 보존하고, 컬럼은 아래 조회 조건에서 사용한다. 규칙을 지키는 조회: ① 게시물 장소 · 사진별 장소 · 피드 지도(`FeedViewQueryAdapter` · `FeedPlaceQueryAdapter`): 장소의 visibility를 보지 않고 게시물 기준만 ② 장소 상세 · 내 지도 저장 대상 · 저장 목록(`SourceVisibilitySql.placeVisibleTo`): 공개 장소 · 내가 만든 장소 · 내가 볼 수 있는 게시물에 올라간 장소 ③ 회원 지도(`PlaceMapQueryAdapter`): 활성 공개 장소(`system=true`면 SYSTEM만), 게시물 장소는 지도 표시 범위(#300)의 `GET /feeds/places/in-bounds`(게시물 기준만) ④ 게시물에 장소 연결(`PlacePersistenceAdapter.findLinkableIds`) · 채팅 장소 카드(`ConversationQueryAdapter`) · 컬렉션 표지(`CollectionQueryAdapter`): 아직 공개 · 내가 만든 장소 기준(게시물로 보이게 된 남의 장소는 포함하지 않음) |

### 8.4 트랜잭션 · 제약 조건 누락

| # | 내용 | 제안 |
| --- | --- | --- |
| 1 ★ | **구매 스냅샷의 사진:** `V202612041000`은 제목·설명·핀·장소 id·순서·이름·주소·좌표·카테고리와 `detail_snapshot`(phone·description·businessHours)만 복사했습니다 | **해결 (#352):** `V202612080010`이 장소 사진 주소와 미디어 id(FK `RESTRICT`)를 추가하고, 구매자 스냅샷 · 소유자 버전 상세가 `imageUrl`을 돌려줍니다. 표지 미디어는 저장하지 않습니다 |
| 2 | 구매자는 구매 버전과 최신 버전 중 무엇을 보나? ("이 버전을 언제든 볼 수 있음" vs "가격 변경 시 기존 구매자 추가 금액 없음") | 상세는 현재 공개·미리보기, 구매 스냅샷 API는 저장된 구매 버전. 버전 목록·상세 API는 소유자 전용으로 결정(#290 · #291) |
| 3 | ERD 내보내기 SQL이 MySQL 문법(백틱), FK가 10개만 있음, PK에 IDENTITY 없음 | Flyway 초기 스크립트를 PostgreSQL 문법으로 작성하고 모든 FK · 주석에 적힌 UNIQUE · CHECK · 부분 UNIQUE 인덱스를 포함 |
| 4 | `UNIQUE(plan_id, position)`, `UNIQUE(user_id, position)`(지도 카테고리), `UNIQUE(feed_id, position)` — 일괄 재배치 중간에 위반 | `DEFERRABLE INITIALLY DEFERRED` 또는 임시 음수 위치로 두 단계 갱신 |
| 5 | 시각 타입 혼용: `feeds`, `comments`, `feed_*`, `comment_likes`만 `TIMESTAMP` | `TIMESTAMPTZ`로 통일 |
| 6 | `collection_purchases.fee_amount` | #440 DDL에 `NOT NULL`·0 이상 제약 적용 |
| 7 | 결제 상태와 READY 만료 | 상태는 `READY`·`APPROVING`·`APPROVED`·`FAILED`로 확정. READY 자동 만료는 후속 |
| 8 | `collection_places` → `saved_places` FK 삭제 정책 | 앱에서 동기 이벤트로 먼저 정리 (6.4). DB는 `RESTRICT` 유지 |
| 9 | `conversations.last_message_id` ↔ `messages.conversation_id` 상호 참조 | 메시지 저장 후 대화방 갱신 순서 고정 |
| 10 | `follows`, `user_blocks` 자기 자신 금지가 주석에만 있음 | CHECK 제약. `follows`는 V20 `ck_follows_not_self`, `user_blocks`는 V33 `ck_user_blocks_not_self`로 반영함 |

### 8.5 서로 충돌하는 규칙

| # | 충돌 | 결정 필요 |
| --- | --- | --- |
| 1 ★ | 일정 공개(API 명세) ↔ 일정은 본인만, 공유는 문구로(프론트 9.3 · 부록 A.1) | 일정을 공개하는가 |
| 2 ★ | 예약 시간 · 이동 시간 · 체류 시간 충돌 검증(이번 요청, PlanRoute 미완료) ↔ 일정 자동 점검 보류(common 부록 A.7) · 체류 시간 제거(프론트 9.3). 또 고정 시각이 `plan_items.fixed_time`과 예약 `start_time` 두 곳에 있음 | 검증 범위, 고정 시각의 기준 컬럼 |
| 3 | prepare ~ confirm 사이 가격 변경 | 구현됨. confirm 시작에서 `PAYMENT_PRICE_CHANGED`, 권한 부여 시 가격 불일치는 롤백 후 보상 (5.2.4) |
| 4 ★ | 최초 열람 기록 | 구현됨. GET은 읽기 전용, POST `…/snapshot/open`에서 최초 시각 기록 (5.2.5) |
| 5 | 크리에이터 박탈(SUSPENDED) · 유료 컬렉션을 PRIVATE으로 바꿀 때(가격은 PUBLIC만) 판매 · 기존 구매자 열람 | **결정 (#352):** 판매는 DB 트리거로 중지하고 자동 재개하지 않음. 기존 구매자는 관리자 숨김만 403 `PURCHASE_SNAPSHOT_HIDDEN`, 그 밖(판매자 정지·탈퇴, 컬렉션 삭제·비공개·무료 전환)은 계속 열람 (5.2.5) |
| 6 | 환불 기한 · 수수료 · 정산 월 | 168시간 미만, 판매 시점 HALF_UP 수수료, Asia/Seoul 월 경계 기준(5.2.5~5.2.6). 원천징수 계산은 후속 |
| 7 | 정지(SUSPENDED) 회원이 할 수 있는 일 (로그인 · 조회 · DM) | 정책. DM은 HTTP와 같이 계정 상태로 제한합니다(5.4.3, common 5.8) |
| 8 | 관리자 승인과 외부 PG 전액 취소 | 관리자도 미열람·미정산·기한 내 신청을 재검증. 외부 취소는 지급 여부에 따라 보류·조정 기록(5.2.5~5.2.6) |
| 9 | 프론트 결제 경로 | `/payments/prepare`·`/payments/confirm` 연동. 레거시 구매·주문 경로는 프록시에서 차단 |

### 8.6 외부 공개 UUID와 내부 BIGINT 기준

| 기준 | 적용 |
| --- | --- |
| **공유 링크로 열리는 리소스는 `public_id`(UUID)** | feeds(`{feedId}`), places, collections, plans |
| **본인 · 참여자 · 관리자만 접근하는 리소스는 BIGINT `id`** + 서비스에서 소유자 확인 | 댓글, 저장 장소, 일정 장소, 구매, 결제, 정산, 알림, 대화방, 메시지, 추출 작업, 미디어, 신고, 제재, 장소 제보(`/admin/place-submissions/{id}`는 DB id 문자열. 응답 `placeId`는 장소 `public_id`) |
| **사용자는 `username`** | `/users/{username}`. 관리자 API만 `{userId}` |
| 변환 위치 | 컨트롤러는 경로 값을 그대로 Command에 담고, **service가 `PlaceQueryUseCase.resolveId(publicId)` 등으로 내부 id로 바꿈**. domain과 다른 모듈 호출은 내부 id(Long)로 통일 |

확인할 것:
- `username`은 바꿀 수 있나? (`PUT /me`) 바꿀 수 있으면 공유된 프로필 링크가 깨집니다.
- 응답에 다른 회원의 내부 `id`를 노출할지 (DM 참여자 등). 제안: 공개 응답은 `username`, 내부 id는 관리자 API에서만.
- 일정이 본인 전용이면(8.5 #1) `plans.public_id`는 지금은 필요 없지만 그대로 둡니다.

### 8.7 그 밖의 미결정 사항

| # | 내용 |
| --- | --- |
| 1 ★ | **Spring Boot 버전:** 요청서는 3.4, `build.gradle`은 4.1.2. 3.4는 오픈소스 지원이 끝난 버전이라 새 프로젝트로 낮추는 것은 권하지 않습니다. 정하면 0.1과 `build.gradle`을 맞춥니다 |
| 2 | enum 값 목록이 없는 컬럼: `media_files.purpose/status`, `places.source_type/category`, `reports.reason`(접수는 `ReportReason` 여섯 값. 컬럼은 문자열이라 기존 다른 값은 관리자 조회에 남음. 상태·대상·처리 액션은 확정), `notifications.type/target_type`, `messages.attachment_type`, `plan_item_reservations.type`, 이동 수단 `mode` |
| 3 | 길찾기 · 날씨 · 메일 제공자 (LLM은 링크 가져오기에 Gemini로 결정, #333). **PG는 토스페이먼츠 직접 연동으로 결정**(5.2.4, 카드 단건 · 전액 취소 · API 개별 연동 키). 가맹 계약과 키 발급은 아직 없음 |
| 4 | 보류 테이블(tags 등)을 Flyway 초기 스크립트에 포함할지 (제안: 보류를 풀 때 마이그레이션 추가) |
| 5 | R2 파일 접근 방식: 공개 버킷이면 비공개 게시물 · 유료 컬렉션 사진이 URL만으로 열림 → 비공개 버킷 + 서명 URL(GET) 여부. **게시물 사진은 공개 버킷 + 랜덤 UUID 파일 이름으로 시작함(PR #168, #155).** 이름을 추측할 수는 없지만, 볼 권한이 있던 사람이 주소를 퍼뜨리면 비공개 글의 사진도 열리는 한계가 있음. 유료 컬렉션 사진은 비공개 버킷 + 서명 GET을 따로 정함. **채팅 사진은 비공개 버킷 + 서명 GET으로 정함(#230, common 5.10).** 같은 방식(`purpose`에 따라 비공개 버킷)을 팔로워 공개 · 나만 보기 게시물 사진에도 쓸 수 있음. **2026-12-01: 게시물 사진도 비공개 버킷(`feed-images`) + 1시간 서명 GET으로 바꿈(#231). 저장소는 Supabase Storage(S3 호환), 나중에 AWS S3로 이전** |
| 6 | DM으로 공유한 FOLLOWERS 게시물을 팔로워가 아닌 상대가 볼 수 있는지 (제안: 열람 시점에 공개 범위 다시 확인) |
| 7 | 해결: 피드 단건 접근(#175), 목록(#91), 신고 접수(#178)가 모두 `Feed.ensureReadable` 한 기준을 씁니다. 팔로워는 `FOLLOWERS` 게시물을 보고 신고할 수 있습니다 |

---

## 9. 기능을 추가할 때의 패키지 배치 규칙

### 9.1 어디에 둘까 — 판단 순서

1. **이 기능이 쓰는(바꾸는) 테이블의 소유 모듈은?** (2.1) → 그 모듈에 둡니다. URL은 상관없습니다.
2. 새 테이블이면, **그 데이터의 규칙을 누가 가장 잘 아는가**로 모듈을 정합니다. 애매하면 팀에서 정하고 2.1 표에 추가합니다.
3. 여러 모듈의 데이터를 함께 바꿔야 하면, **주된 변경이 일어나는 모듈**에 유스케이스를 두고 나머지는 공개 포트로 부릅니다 (6.3).
4. 그 의존이 6.2 그래프에 없으면, 코드보다 **문서 · ArchUnit 허용 목록을 먼저** 고치는 PR을 올립니다.

### 9.2 모듈 안에서 어디에 둘까

| 만들 것 | 위치 | 판단 기준 |
| --- | --- | --- |
| 새 API | `adapter/in/web/<리소스>Controller` + `request/` · `response/` | 관리자 API면 `adapter/in/web/admin/` |
| 새 동작 | 기존 `<리소스>CommandUseCase`에 메서드 추가 | 새 인터페이스는 4.3 분리 조건일 때만 |
| 새 조회 화면 | `<리소스>QueryUseCase` + `QueryPort` 메서드 | 여러 테이블 JOIN이면 domain을 거치지 않음 |
| 업무 규칙 | 모델 하나의 규칙 → `domain/model` 메서드, 여러 모델 · 외부 값이 필요 → `domain/policy` | service에 `if`로 규칙을 쓰지 않음 |
| 검증 있는 값 | `domain/vo` | 두 곳 이상에서 같은 검증을 할 때 |
| 새 테이블 | 소유 모듈 `persistence/entity` + Flyway `V{n}__*.sql` | 4.2 단계에 따라 domain 모델 여부 결정 |
| 외부 API | `application/port/out/<역할>Port` + `adapter/out/external/<대상>/` | 외부 응답 DTO는 어댑터 밖으로 내보내지 않음 |
| 다른 모듈 기능 사용 | service에서 그 모듈의 in-port 호출 | out-port를 새로 만들지 않음 (SPI 예외만) |
| 다른 모듈에 알리기 | `domain/event`에 이벤트 + service에서 발행 | 구독은 받는 모듈의 `adapter/in/event` |
| 예약 작업 | `adapter/in/scheduler` → in-port 호출 | 로직은 service에 |
| 오류 | 모듈 `<Module>ErrorCode`에 추가 | `common`에 추가하지 않음 |

### 9.3 만들지 않을 것

- 메서드 하나짜리 UseCase 인터페이스를 동작마다 만들지 않습니다 (4.3).
- 규칙 없는 테이블에 domain 모델 · Mapper를 만들지 않습니다 (4.2 2단계).
- 서비스끼리 서로 호출하지 않습니다. 공통 로직은 domain으로 내리고, 다른 모듈이면 in-port를 씁니다.
- 구현이 하나뿐인 외부 연동에 팩토리 · 전략 계층을 얹지 않습니다. 두 번째 구현이 생길 때 선택 로직을 추가합니다 (`RoutingWebContentFetchAdapter`처럼).
- `common`에 업무 규칙을 넣지 않습니다 (4.5).

### 9.4 PR 체크리스트

- [ ] 새 클래스가 소유 모듈 · 올바른 계층에 있다 (9.1, 9.2)
- [ ] domain에 Spring · JPA import가 없다
- [ ] 다른 모듈은 in-port · dto · event로만 쓴다. 새 모듈 의존이면 6.2와 `ArchitectureTest`를 함께 고쳤다
- [ ] 권한 확인(소유자 · 공개 범위 · 차단)이 service에 있다
- [ ] 외부 API 호출이 트랜잭션 밖에 있다
- [ ] 스키마 변경은 새 Flyway 파일이고, ERD도 갱신했다
- [ ] domain 단위 테스트 + (쿼리를 바꿨다면) Persistence 통합 테스트가 있다

### 9.5 이름 규칙

| 대상 | 규칙 | 예 |
| --- | --- | --- |
| 모듈 패키지 | 소문자 한 단어 | `savedplace`, `placeimport` |
| 모델 · VO · 정책 | 명사 / 정책은 판단 내용 + `Policy` · 계산은 `Calculator` | `Plan`, `CollectionPrice`, `RefundWindowPolicy`, `SettlementCalculator` |
| 이벤트 | 과거형(완료) 또는 진행형(직전) + `Event`, record | `FeedLikedEvent`, `SavedPlaceDeletingEvent` |
| in-port | `<대상>CommandUseCase` · `<대상>QueryUseCase` · `<흐름>UseCase` | `PlanQueryUseCase`, `LoginUseCase` |
| dto | `<동사><대상>Command` · `<대상>Query` · `<대상>Result` | `CreatePlanCommand`, `PlanDetailResult` |
| out-port | `<대상>PersistencePort` · `<모듈>QueryPort` · `<역할>Port` | `PlanPersistencePort`, `WeatherPort` |
| service | in-port 이름의 `UseCase` → `Service`. 트랜잭션 단계 클래스는 `<흐름>Steps` | `PlanCommandService`, `PaymentApprovalSteps` |
| controller | `<리소스>Controller` (URL 용어), 관리자는 `Admin<리소스>Controller` | `FeedController`, `AdminCreatorController` |
| web dto | `<동작><리소스>Request` · `<리소스>Response` | `CreateFeedRequest`, `FeedResponse` |
| JPA | `<테이블 단수>JpaEntity`, `<테이블 단수>JpaRepository` | `PlanItemJpaEntity` |
| adapter | `<기술 · 대상><역할>Adapter` | `KakaoLocalSearchAdapter`, `S3StorageAdapter` |
| 리스너 · 스케줄러 | `<이벤트 또는 작업>Listener` · `<작업>Scheduler` | `ImportJobRequestedListener`, `MonthlySettlementScheduler` |
| 테스트 | `<대상>Test`, 통합은 `<대상>IntegrationTest` | `VisitOrderOptimizerTest` |

---

## 부록 A. 보류 기능을 다시 넣을 때의 위치

[common_blueprint.md](common_blueprint.md) 7장의 보류 기능은 지금 구조에 넣지 않았습니다. 보류를 풀면 아래 위치에 추가하며, 기존 모듈 구조는 바뀌지 않습니다.

| 기능 | 위치 | 의존 |
| --- | --- | --- |
| 태그 (`tags`, `feed_tags`, `place_tags`, `user_tag_stats`) | 새 모듈 `tag`. 게시물 작성·수정 시 `feed`가 `TagUseCase`를 호출해 태그 연결과 통계(`place_tags.count`, `user_tag_stats.score`) 갱신을 같은 트랜잭션에서 요청 | `feed → tag` 한 방향. `tag`가 `feed` 이벤트를 구독하면 순환이 생기므로 이벤트는 쓰지 않음 |
| 지도 공개 범위 | `user`의 사용자 설정 (컬럼 추가 필요, 8.1 #3) | `savedplace`가 `UserSettingsUseCase` 조회 |
| 알림 전체 읽음 | `NotificationUseCase.markAllRead` | 변화 없음 |
| AI 일정 추천 | `plan`에 `PlanRecommendationUseCase` + `PlanRecommenderPort` (`adapter/out/external/llm/`) | `plan → savedplace, place` (기존) |
| 일정 자동 점검 (영업시간) | `plan/domain/policy/ScheduleConflictChecker`에 영업시간 경고 추가, 값은 `PlaceQueryUseCase`가 `OpeningHoursPolicy`로 제공 | 기존 |

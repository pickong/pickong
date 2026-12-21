import type { NextConfig } from "next";

/**
 * 브라우저의 /api/* 요청을 어디로 보낼지 정합니다. 둘 다 서버 시작(배포는 빌드) 시 읽는 환경 변수입니다.
 * - API_BASE_URL: 기본 목적지. 개발은 mock 서버(localhost:4000), 배포는 백엔드 주소
 * - BACKEND_URL: 개발 중에만 씁니다. 정하면 BACKEND_PATHS의 경로만 이 백엔드(예: localhost:8080)로 보내고,
 *   나머지(아직 백엔드에 없는 API)는 API_BASE_URL(mock)로 보냅니다. 정하지 않으면 전부 API_BASE_URL로 갑니다.
 */
const apiBaseUrl = (process.env.API_BASE_URL ?? "http://localhost:4000").replace(/\/+$/, "");
const backendUrl = process.env.BACKEND_URL?.replace(/\/+$/, "");
const adminPlaceDetailPath = "/api/v1/admin/places/:placeId";
/**
 * 공개 버킷(public-images) 사진의 호스트. Supabase: 프로젝트ID.supabase.co (백엔드 STORAGE_PUBLIC_BASE_URL의 호스트)
 * *.supabase.co처럼 넓게 열면 우리 이미지 최적화 서버가 남의 프로젝트 사진까지 변환해 주므로 정확한 호스트 하나만 허용함
 */
const mediaPublicHost = process.env.MEDIA_PUBLIC_HOST;

/**
 * 백엔드에 구현된 API. 백엔드에 새 API가 생기면 여기에 경로를 추가합니다.
 * 쿠키를 주고받는 소셜 로그인 시작 · 콜백도 /api/v1/auth 아래라 같이 백엔드로 갑니다.
 */
const BACKEND_PATHS = [
  "/api/v1/auth/:path*",
  "/api/v1/me",
  // 구매 내역 · 상세 · 스냅샷과 회원 환불.
  "/api/v1/me/purchases",
  "/api/v1/me/purchases/:path*",
  "/api/v1/purchases/:purchaseId/refunds",
  // 프로필 사진 바꾸기 · 기본 이미지로 (#459). 사진 업로드(/api/v1/media/…)는 아래에서 백엔드로 감
  "/api/v1/me/profile-image",
  "/api/v1/me/social-accounts/:path*",
  "/api/v1/terms/:path*",
  "/api/v1/me/agreements",
  "/api/v1/me/agreements/:path*",
  "/api/v1/me/withdrawal",
  // 푸시 알림 설정. 화면의 '이벤트 · 혜택'은 위의 약관 동의(/me/agreements)로 바꿉니다
  "/api/v1/me/notification-settings",
  // 지도 표시 범위 (#300). 게시물 장소 층(/feeds/places/in-bounds)은 아래 피드 경로와 함께 백엔드로 갑니다
  "/api/v1/me/map-settings",
  // 내 지도 카테고리 칩: 보일 칩과 순서 (#294)
  "/api/v1/me/map-categories",
  // 직접 등록한 장소 목록 (#506). 정확히 이 경로만이라 장소별 태그(/me/places/:id/tags)는 계속 mock으로 갑니다
  "/api/v1/me/places",
  // 새 게시물 · 컬렉션의 기본 공개 범위 (#482)
  "/api/v1/me/default-visibility",
  // 관심사 목록(로그인 전 가입 화면) · 내 관심사 (#595)
  "/api/v1/interests",
  "/api/v1/me/interests",
  // 푸시를 받는 기기 (#383, common 5.21)
  "/api/v1/me/devices",
  "/api/v1/me/devices/:path*",
  // 저장 장소(내 지도 목록 · 저장 · 수정 · 삭제)와 저장 장소 사진 등록 · 삭제 (#292 · #293 · #301).
  // 지도 · 장소 검색은 MEMBER_MAP_BACKEND=1이 아니면 mock이라, mock 장소(p-momo 등)를 저장하면 백엔드가 거절합니다(400 · 404).
  "/api/v1/saved-places",
  "/api/v1/saved-places/:path*",
  // 주소로 위치 찾기 (#629, common 5.31). 행정안전부 도로명주소 API는 백엔드만 부릅니다
  "/api/v1/addresses/:path*",
  "/api/v1/admin/users/:path*",
  "/api/v1/admin/feeds/:path*",
  "/api/v1/admin/collections/:path*",
  "/api/v1/admin/comments/:path*",
  "/api/v1/admin/reports/:path*",
  "/api/v1/admin/inquiries",
  "/api/v1/admin/voc/:path*",
  "/api/v1/admin/inquiries/:path*",
  "/api/v1/inquiries",
  "/api/v1/inquiries/:inquiryId",
  "/api/v1/admin/auth/csrf",
  "/api/v1/admin/auth/login",
  "/api/v1/admin/auth/me",
  "/api/v1/admin/auth/logout",
  "/api/v1/admin/audit-logs",
  "/api/v1/admin/audit-logs/export",
  // 관리자 · 스태프 계정 관리 (#502)
  "/api/v1/admin/accounts",
  "/api/v1/admin/accounts/:path*",
  "/api/v1/admin/access-logs",
  "/api/v1/admin/ip-blocks",
  "/api/v1/admin/ip-blocks/:path*",
  "/api/v1/admin/stats/:path*",
  "/api/v1/admin/system-status",
  // 백엔드 연결 전. 실제 서버 모드에서 예시 숫자가 진짜처럼 보이지 않게 함
  // 정산도 백엔드 연결 전. 예시 금액을 실제 정산으로 착각하지 않게 함
  "/api/v1/admin/settlements",
  "/api/v1/admin/settlements/:path*",
  "/api/v1/admin/refunds",
  "/api/v1/admin/refunds/:path*",
  "/api/v1/admin/api-usage",
  "/api/v1/admin/api-usage/:path*",
  // 약관 현황(#468)은 백엔드 연결 전. 실제 서버 모드에서 예시 숫자가 진짜처럼 보이지 않게 함
  "/api/v1/admin/terms",
  "/api/v1/visits",
  // 크리에이터 신청·심사. 각 경로는 받은 주소를 그대로 같은 백엔드로 보냅니다.
  "/api/v1/admin/creators/apply/count",
  "/api/v1/admin/creators/apply",
  "/api/v1/admin/creators/apply/:applicationId",
  "/api/v1/admin/creator-grades",
  "/api/v1/admin/creator-grades/:gradeId",
  "/api/v1/admin/creators/:userId/grade",
  "/api/v1/creators/apply",
  "/api/v1/me/creator",
  "/api/v1/me/creator/payout-account",
  "/api/v1/me/creator/earnings",
  "/api/v1/admin/places",
  "/api/v1/admin/media/presigned",
  "/api/v1/admin/media/:mediaId/confirm",
  // 프로필 상단(사용자 정보)과 컬렉션 탭. 게시물 · 방문 탭은 아래 피드 경로입니다.
  "/api/v1/users/:username",
  "/api/v1/users/:username/collections",
  // 컬렉션: 내 목록 · 만들기, 상세 · 수정 · 삭제, 장소 담기 · 순서 바꾸기 (#283 · #286 · #287 · #289, #146), 판매 버전 (#290 · #291).
  // 옛 구매 경로(/collections/{id}/purchase, /payments/orders)는 proxy.ts에서 막습니다.
  "/api/v1/payments/prepare",
  "/api/v1/payments/confirm",
  "/api/v1/me/payments",
  "/api/v1/collections",
  // 내 컬렉션 순서 (#584). 아래 :id 경로도 잡지만, 같은 모양의 경로가 백엔드에 따로 있다는 걸 보이려고 적어 둡니다.
  // 백엔드에 이 API가 없을 때 BACKEND_URL을 켜면 PUT /collections/{collectionId}로 가므로 백엔드(#590)를 먼저 받습니다.
  "/api/v1/collections/reorder",
  "/api/v1/collections/:id",
  "/api/v1/collections/:id/items",
  "/api/v1/collections/:id/items/reorder",
  "/api/v1/collections/:id/rating",
  // 판매 버전 목록 · 상세 (소유자 전용, #290 · #291)
  "/api/v1/collections/:id/versions",
  "/api/v1/collections/:id/versions/:versionNo",
  // 통합 검색(게시물 · 사용자 · 컬렉션, common 5.20, #372). 홈 검색과 DM 대화 상대 찾기(type=user)가 씁니다.
  // 지도 장소 검색(/places/search, #430)은 장소 상세와 같이 MEMBER_MAP_BACKEND=1일 때만 백엔드로 갑니다(src/proxy.ts).
  "/api/v1/search",
  // 팔로우 · 취소 (#234), 팔로워 · 팔로잉 목록 (#358)
  "/api/v1/users/:username/follow",
  "/api/v1/users/:username/followers",
  "/api/v1/users/:username/following",
  // 차단 · 해제, 내 차단 목록 (#179). 채팅방의 차단 해제도 같은 경로 (#256)
  "/api/v1/users/:username/block",
  "/api/v1/me/blocks",
  // 피드: 목록 · 작성 · 상세(/feeds/places 지도도 이 패턴) · 좋아요 · 북마크 · 프로필 게시물 탭, 사진 업로드
  "/api/v1/feeds",
  "/api/v1/feeds/:id",
  "/api/v1/feeds/places/in-bounds",
  // 게시물 대표 사진(302 → 서명 주소). 채팅의 게시물 카드가 씀
  "/api/v1/feeds/:id/cover",
  "/api/v1/feeds/:id/likes",
  "/api/v1/feeds/:id/bookmarks",
  // 댓글: 목록 · 작성, 수정 · 삭제, 답글 목록, 댓글 좋아요
  "/api/v1/feeds/:id/comments",
  "/api/v1/feeds/:id/comments/:path*",
  "/api/v1/users/:username/feeds",
  // 내 프로필 북마크 탭 (#420)
  "/api/v1/me/bookmarked-feeds",
  // 프로필 방문 지도: 게시물에 올린 장소 (#360)
  "/api/v1/users/:username/places",
  "/api/v1/media/:path*",
  // 1:1 DM (목록 · 열기 · 내역 · 읽음). 보내기 · 실시간은 rewrites를 거치지 않는 WebSocket(NEXT_PUBLIC_WS_URL)입니다.
  "/api/v1/conversations",
  "/api/v1/conversations/:path*",
  // 앱 안 알림: 목록 · 안 읽은 수 · 읽음 (#319). 새 알림 소식은 대화와 같은 WebSocket
  "/api/v1/notifications",
  "/api/v1/notifications/:path*",
  // AI 링크 가져오기 (#333): 시작 · 상태 · 그만두기. 고른 장소 저장은 위의 /saved-places
  "/api/v1/place-imports",
  "/api/v1/place-imports/:path*",
  // 일정: 목록 · 만들기 · 상세 · 장소 목록 · 상태 · 삭제 · 방문 기록 (#342). 장소 검색(/places/search)은 MEMBER_MAP_BACKEND=1이
  // 아니면 mock이라, 검색으로 고른 mock 장소(p-momo 등)를 넣으면 백엔드가 404 PLACE_NOT_FOUND로 거절합니다(#430, src/proxy.ts).
  "/api/v1/plans",
  "/api/v1/plans/:path*",
  // 회원 신고 접수(게시물 · 댓글). 관리자 신고 처리는 위 /admin/reports
  "/api/v1/reports",
  // 저장 장소 자격 조회와 회원 접수 · 관리자 심사는 같은 백엔드를 사용합니다.
  "/api/v1/place-submissions",
  "/api/v1/admin/place-submissions/:path*",
  // 매출 (#442): 백엔드를 연결한 실행에서 mock의 예시 금액이 보이지 않게 함. API가 없으면 오류로 표시
  "/api/v1/admin/sales/:path*",
];

const nextConfig: NextConfig = {
  logging: {
    incomingRequests: {
      ignore: [/^\/api\/v1\/admin\/media\/[^/?]+\/upload(?:\?|$)/],
    },
  },
  output: "standalone",
  cacheComponents: true,
  devIndicators: false,
  partialPrefetching: true,
  images: {
    // 온보딩에서 기본값으로 보여 주는 소셜 계정 프로필 사진 (카카오 · Google)
    remotePatterns: [
      { protocol: "https", hostname: "*.kakaocdn.net" },
      { protocol: "https", hostname: "lh3.googleusercontent.com" },
      // 공개 버킷 사진 (관리자 장소 사진). MEDIA_PUBLIC_HOST 하나의 공개 사진 경로만 허용
      ...(mediaPublicHost
        ? [{ protocol: "https" as const, hostname: mediaPublicHost, pathname: "/storage/v1/object/public/**" }]
        : []),
      // 게시물 · 채팅 사진 서명 주소(#231)는 넣지 않음: Photo가 최적화 없이 그려서(shared/lib/imageSource)
      // 호스트 검사를 거치지 않음. 넣으면 최적화 서버(/_next/image)가 아무 저장소의 서명 주소든 받아서 변환해 줌
    ],
  },
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  async rewrites() {
    // 위에서부터 처음 맞는 규칙이 적용됩니다.
    const toBackend = backendUrl ? [
      ...BACKEND_PATHS.map((source) => ({ source, destination: `${backendUrl}${source}` })),
      // The reserved Mock photo path must stay on the Mock server. Only capture on the source.
      { source: `${adminPlaceDetailPath}((?!mock-media(?:/|$))[^/]+)`, destination: `${backendUrl}${adminPlaceDetailPath}` },
    ] : [];
    return [...toBackend, { source: "/api/:path*", destination: `${apiBaseUrl}/api/:path*` }];
  },
};

export default nextConfig;

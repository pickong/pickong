import { NextResponse, type NextRequest } from "next/server";
import { mockOnlyApi } from "./shared/config/mockOnlyApi.server";

/**
 * Mixed·Real에서 Mock으로 넘기면 안 되는 경로.
 * 예전 계좌 경로와 summary는 백엔드에 없습니다. 정산 계좌는 /me/creator/payout-account로 백엔드에 있습니다.
 * 응답으로 끊어서 Cookie·Authorization·CSRF가 Mock에 닿지 않고 Set-Cookie도 없습니다.
 */
const BLOCKED_WHEN_NOT_MOCK = new Set([
  "/api/v1/me/creator/account",
  "/api/v1/admin/summary",
]);

// GET and POST share /places; Next rewrites alone cannot select by HTTP method.
// - POST /places(내 장소 만들기, #312): BACKEND_URL만 정하면 백엔드로 (내 지도 저장과 같이 BACKEND_PATHS의 /saved-places와 짝)
// - PATCH · DELETE /places/{UUID}(직접 등록한 장소 수정 #507 · 삭제 #508): 만들기와 같이 BACKEND_URL만 정하면 백엔드로.
//   수정 화면은 장소 상세(GET /places/{UUID})를 먼저 불러서, 화면 전체 흐름은 MEMBER_MAP_BACKEND=1일 때 동작합니다.
// - 회원 지도 조회(GET /places, GET /places/representatives, GET /places/{UUID})와 장소 검색(GET /places/search, #430): BACKEND_URL + MEMBER_MAP_BACKEND=1일 때만 백엔드로.
//   검색 결과를 누르면 장소 상세로 가므로 둘을 같이 보냅니다(검색만 백엔드면 백엔드 장소 id로 mock 상세를 불러 404).
// 저장 장소(/saved-places, 사진 포함)는 BACKEND_URL만 정하면 next.config의 BACKEND_PATHS로 갑니다 (#301).
export function proxy(request: NextRequest) {
  const path = request.nextUrl.pathname;
  if (path === "/api/v1/payments/orders" || /^\/api\/v1\/collections\/[^/]+\/purchase$/.test(path)) {
    return NextResponse.json(
      { status: 409, code: "COLLECTION_PURCHASE_UNAVAILABLE", message: "구매 기능을 준비하고 있어요." },
      { status: 409, headers: { "cache-control": "no-store" } },
    );
  }
  if (BLOCKED_WHEN_NOT_MOCK.has(path) && !mockOnlyApi()) {
    return NextResponse.json(
      { status: 404, code: "NOT_FOUND", message: "아직 연결되지 않은 기능이에요." },
      { status: 404, headers: { "cache-control": "no-store" } },
    );
  }
  const backend = process.env.BACKEND_URL;
  const placeById = /^\/api\/v1\/places\/[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(path);
  const mapRead = request.method === "GET" &&
    (path === "/api/v1/places" || path === "/api/v1/places/search" || path === "/api/v1/places/representatives" || placeById);
  const createMyPlace = request.method === "POST" && path === "/api/v1/places";
  const changeMyPlace = (request.method === "PATCH" || request.method === "DELETE") && placeById;
  const toBackend = createMyPlace || changeMyPlace || (mapRead && process.env.MEMBER_MAP_BACKEND === "1");
  if (!backend || !toBackend) {
    return NextResponse.next();
  }
  const target = new URL(path, backend);
  target.search = request.nextUrl.search;
  return NextResponse.rewrite(target);
}

export const config = {
  matcher: [
    "/api/v1/collections/:collectionId/purchase",
    "/api/v1/payments/orders",
    "/api/v1/places",
    "/api/v1/places/:placeId",
    "/api/v1/me/creator/account",
    "/api/v1/admin/summary",
  ],
};

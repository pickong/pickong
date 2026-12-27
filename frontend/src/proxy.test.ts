import { NextRequest } from "next/server";
import { afterEach, expect, it, vi } from "vitest";
import { proxy } from "./proxy";

vi.mock("server-only", () => ({}));

const detail = "/api/v1/places/6f335aff-6bb4-4b32-8d04-98fcbaef1042";
const list = "/api/v1/places?bbox=126,37,127,38&category=CAFE&cluster=false";
const saved = "/api/v1/saved-places";
const backend = "http://backend.example.invalid";
const rewrite = (path: string, method = "GET") =>
  proxy(new NextRequest("http://localhost:3000" + path, { method })).headers.get("x-middleware-rewrite");

afterEach(() => {
  vi.unstubAllEnvs();
  vi.resetModules();
});

it("선택적 회원 지도 모드는 URL 힌트 없이 지도 GET · 장소 검색만 백엔드로 보냅니다 (저장 장소는 BACKEND_PATHS, #301 · #430)", () => {
  vi.stubEnv("MEMBER_MAP_BACKEND", "1");
  vi.stubEnv("BACKEND_URL", backend);
  expect(rewrite(list)).toBe(backend + list);
  expect(rewrite(detail)).toBe(backend + detail);
  for (const method of ["GET", "POST", "PATCH", "DELETE"]) {
    expect(rewrite(saved, method)).toBeNull();
  }
  expect(rewrite("/api/v1/places", "POST")).toBe(backend + "/api/v1/places");
  // 장소 검색은 상세와 같이 백엔드로: 검색 결과(백엔드 id)를 눌러 여는 상세도 백엔드라야 하기 때문 (#430)
  expect(rewrite("/api/v1/places/search?q=test&lat=37.5&lng=127")).toBe(backend + "/api/v1/places/search?q=test&lat=37.5&lng=127");
  expect(rewrite("/api/v1/places/search", "POST")).toBeNull();
  // 지도 대표 장소도 지도 조회와 같은 백엔드로 (common 5.32)
  expect(rewrite("/api/v1/places/representatives?bbox=1,2,3,4&zoom=14")).toBe(backend + "/api/v1/places/representatives?bbox=1,2,3,4&zoom=14");
  expect(rewrite("/api/v1/places/representatives", "POST")).toBeNull();
  expect(rewrite("/api/v1/places/p42")).toBeNull();
  expect(rewrite(detail, "POST")).toBeNull();
});

it.each([
  ["http://backend.example.invalid", "http://localhost:4000"],
  ["", "https://api.example.invalid"],
  ["", "http://localhost:4000"],
])("정산과 수익은 설정된 API로 전달합니다 (%s, %s)", async (override, base) => {
  vi.stubEnv("BACKEND_URL", override);
  vi.stubEnv("API_BASE_URL", base);
  const { default: nextConfig } = await import("../next.config");
  const rules = await nextConfig.rewrites?.();
  if (!Array.isArray(rules)) throw new Error("Expected ordered rewrites");
  for (const source of ["/api/v1/me/creator/earnings", "/api/v1/admin/settlements", "/api/v1/admin/settlements/:path*"]) {
    const index = rules.findIndex((rule) => rule.source === source);
    if (override) {
      expect(index).toBeGreaterThanOrEqual(0);
      expect(index).toBeLessThan(rules.length - 1);
      expect(rules[index].destination).toBe(override + source);
    } else {
      expect(index).toBe(-1);
    }
    expect(proxy(new NextRequest("http://localhost:3000" + source)).status).toBe(200);
  }
  expect(rules.at(-1)).toEqual({ source: "/api/:path*", destination: base + "/api/:path*" });
});

it("Mixed·Real에서는 관리자 summary를 Mock으로 넘기지 않습니다", () => {
  vi.stubEnv("BACKEND_URL", backend);
  const blocked = proxy(new NextRequest("http://localhost:3000/api/v1/admin/summary", {
    headers: { cookie: "pickong_admin_sid=real-session", authorization: "Bearer member", "x-xsrf-token": "real-csrf" },
  }));
  expect(blocked.status).toBe(404);
  expect(blocked.headers.get("x-middleware-rewrite")).toBeNull();
  expect(blocked.headers.get("set-cookie")).toBeNull();
});

it("Mock-only에서는 계좌·수익·summary를 기존 rewrite에 맡깁니다", () => {
  vi.stubEnv("BACKEND_URL", "");
  vi.stubEnv("API_BASE_URL", "http://localhost:4000");
  for (const path of ["/api/v1/me/creator/account", "/api/v1/me/creator/earnings", "/api/v1/admin/summary"]) {
    const response = proxy(new NextRequest("http://localhost:3000" + path, { method: path.endsWith("account") ? "PUT" : "GET" }));
    expect(response.headers.get("x-middleware-rewrite")).toBeNull();
    expect(response.status).not.toBe(404);
  }
});

it.each([
  ["http://backend.example.invalid", "http://localhost:4000", "mixed"],
  ["", "https://api.example.invalid", "real"],
  ["", "http://localhost:4000", "mock"],
])("회원·관리자 환불 경로가 설정된 API로 전달됩니다 (%s %s %s)", async (override, base, mode) => {
  vi.stubEnv("BACKEND_URL", override);
  vi.stubEnv("API_BASE_URL", base);
  const { default: nextConfig } = await import("../next.config");
  const routes = await nextConfig.rewrites?.();
  if (!Array.isArray(routes)) throw new Error("Expected ordered rewrites");
  for (const source of ["/api/v1/purchases/:purchaseId/refunds", "/api/v1/admin/refunds", "/api/v1/admin/refunds/:path*"]) {
    if (mode === "mixed") expect(routes).toContainEqual({ source, destination: override + source });
    else expect(routes.some((r) => r.source === source)).toBe(false);
  }
  expect(routes.at(-1)).toEqual({ source: "/api/:path*", destination: base + "/api/:path*" });
  const request = new NextRequest("http://localhost:3000/api/v1/purchases/15/refunds", { method: "POST" });
  expect(proxy(request).status).toBe(200);
});

it("기본 설정은 기존 회원 지도·상세·저장 라우팅을 유지합니다", () => {
  vi.stubEnv("MEMBER_MAP_BACKEND", "");
  vi.stubEnv("BACKEND_URL", backend);
  expect(rewrite(list)).toBeNull();
  expect(rewrite(detail)).toBeNull();
  expect(rewrite("/api/v1/places/search?q=test")).toBeNull();
  expect(rewrite("/api/v1/places/representatives?bbox=1,2,3,4&zoom=14")).toBeNull();
  expect(rewrite(saved, "POST")).toBeNull();
});

it("내 장소 만들기(POST /places)는 BACKEND_URL만 정하면 백엔드로 가고, 같은 경로의 GET은 그대로입니다 (#312)", () => {
  vi.stubEnv("MEMBER_MAP_BACKEND", "");
  vi.stubEnv("BACKEND_URL", backend);
  expect(rewrite("/api/v1/places", "POST")).toBe(backend + "/api/v1/places");
  expect(rewrite(list)).toBeNull();
  expect(rewrite(detail, "POST")).toBeNull();

  vi.stubEnv("BACKEND_URL", "");
  expect(rewrite("/api/v1/places", "POST")).toBeNull();
});

it("직접 등록한 장소 수정(PATCH /places/{UUID})은 BACKEND_URL만 정하면 백엔드로 가고, 같은 경로의 GET은 그대로입니다 (#507)", () => {
  vi.stubEnv("MEMBER_MAP_BACKEND", "");
  vi.stubEnv("BACKEND_URL", backend);
  expect(rewrite(detail, "PATCH")).toBe(backend + detail);
  expect(rewrite(detail)).toBeNull();
  // mock 장소 id(UUID가 아님)와 목록 경로의 PATCH는 보내지 않습니다
  expect(rewrite("/api/v1/places/p42", "PATCH")).toBeNull();
  expect(rewrite("/api/v1/places", "PATCH")).toBeNull();

  vi.stubEnv("BACKEND_URL", "");
  expect(rewrite(detail, "PATCH")).toBeNull();
});

it("직접 등록한 장소 삭제(DELETE /places/{UUID})도 BACKEND_URL만 정하면 백엔드로 갑니다 (#508)", () => {
  vi.stubEnv("MEMBER_MAP_BACKEND", "");
  vi.stubEnv("BACKEND_URL", backend);
  expect(rewrite(detail, "DELETE")).toBe(backend + detail);
  // mock 장소 id(UUID가 아님)와 목록 경로의 DELETE는 보내지 않습니다
  expect(rewrite("/api/v1/places/p42", "DELETE")).toBeNull();
  expect(rewrite("/api/v1/places", "DELETE")).toBeNull();

  vi.stubEnv("BACKEND_URL", "");
  expect(rewrite(detail, "DELETE")).toBeNull();
});

it("BACKEND_URL만 정하면 저장 장소와 저장 장소 사진 경로가 백엔드로 갑니다 (MEMBER_MAP_BACKEND와 관계없음, #301)", async () => {
  vi.stubEnv("BACKEND_URL", "http://backend.example.invalid:8080");
  vi.stubEnv("MEMBER_MAP_BACKEND", "");
  const { default: nextConfig } = await import("../next.config");
  const routes = await nextConfig.rewrites?.();
  if (!Array.isArray(routes)) throw new Error("Expected ordered rewrites");
  for (const source of ["/api/v1/saved-places", "/api/v1/saved-places/:path*"]) {
    expect(routes).toContainEqual({ source, destination: `http://backend.example.invalid:8080${source}` });
  }
  // 백엔드 규칙이 mock으로 보내는 /api/:path*보다 앞에 있어야 합니다 (처음 맞는 규칙 적용)
  const savedIndex = routes.findIndex(({ source }) => source === "/api/v1/saved-places/:path*");
  const mockIndex = routes.findIndex(({ source }) => source === "/api/:path*");
  expect(savedIndex).toBeGreaterThanOrEqual(0);
  expect(savedIndex).toBeLessThan(mockIndex);
});

it("BACKEND_URL이 없으면 저장 장소도 mock(API_BASE_URL)으로 갑니다", async () => {
  vi.stubEnv("BACKEND_URL", "");
  const { default: nextConfig } = await import("../next.config");
  const routes = await nextConfig.rewrites?.();
  if (!Array.isArray(routes)) throw new Error("Expected ordered rewrites");
  expect(routes.some(({ source }) => source.startsWith("/api/v1/saved-places"))).toBe(false);
});

it("관리자 상세 rewrite는 source의 사진 경로 제외 조건을 destination에 복사하지 않습니다", async () => {
  vi.stubEnv("BACKEND_URL", "http://backend.example.invalid:8080");
  const { default: nextConfig } = await import("../next.config");
  const routes = await nextConfig.rewrites?.();
  if (!Array.isArray(routes)) throw new Error("Expected ordered rewrites");
  const sources = routes.map(({ source }) => source);
  const count = sources.indexOf("/api/v1/admin/creators/apply/count");
  const list = sources.indexOf("/api/v1/admin/creators/apply");
  const review = sources.indexOf("/api/v1/admin/creators/apply/:applicationId");
  expect(count).toBeGreaterThanOrEqual(0);
  expect(list).toBeGreaterThan(count);
  expect(review).toBeGreaterThan(list);
  expect(sources).toContain("/api/v1/creators/apply");
  expect(sources).toContain("/api/v1/me/creator");
  expect(sources.some((source) => source === "/api/v1/me/creator/:path*" || source === "/api/v1/creators/:path*" || source === "/api/v1/admin/:path*")).toBe(false);
  expect(routes.find(({ source }) => source.startsWith("/api/v1/admin/places/:placeId"))).toEqual({
    source: "/api/v1/admin/places/:placeId((?!mock-media(?:/|$))[^/]+)",
    destination: "http://backend.example.invalid:8080/api/v1/admin/places/:placeId",
  });
});

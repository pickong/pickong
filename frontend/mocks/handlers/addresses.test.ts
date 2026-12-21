import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { createRouter } from "../router.ts";
import { addressRoutes } from "./addresses.ts";

/** 주소로 위치 찾기 mock이 백엔드와 같은 모양 · 규칙인지 확인합니다 (#629, common 5.31). */
describe("주소 검색 mock", () => {
  let server: Server;
  let base: string;

  beforeAll(async () => {
    const router = createRouter(addressRoutes);
    server = createServer((req, res) => router(req, res));
    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", () => resolve()));
    base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  });

  afterAll(async () => {
    await new Promise<void>((resolve, reject) => server.close((error) => (error ? reject(error) : resolve())));
  });

  const get = async (path: string) => {
    const response = await fetch(`${base}/api/v1${path}`);
    return { status: response.status, json: await response.json() };
  };

  it("도로명 · 건물 이름으로 찾고 { addresses, totalCount }를 돌려준다", async () => {
    const { status, json } = await get(`/addresses/search?q=${encodeURIComponent("왕십리로 83")}`);
    expect(status).toBe(200);
    expect(json.totalCount).toBe(1);
    expect(json.addresses[0]).toEqual({
      id: "1120011400-112003005011-0-83-21",
      roadAddress: "서울특별시 성동구 왕십리로 83-21",
      jibunAddress: "서울특별시 성동구 성수동1가 685-700 아크로 서울포레스트",
      buildingName: "아크로 서울포레스트",
      zipCode: "04769",
    });
    expect((await get(`/addresses/search?q=${encodeURIComponent("서울숲")}`)).json.totalCount).toBe(2);
  });

  it("정리한 검색어가 2자 미만이면 빈 결과, 시도 이름만이면 400", async () => {
    expect((await get(`/addresses/search?q=${encodeURIComponent(" % 가 ")}`)).json).toEqual({ addresses: [], totalCount: 0 });
    const broad = await get(`/addresses/search?q=${encodeURIComponent("서울")}`);
    expect(broad.status).toBe(400);
    expect(broad.json.code).toBe("ADDRESS_QUERY_TOO_BROAD");
  });

  it("고른 주소의 위치를 돌려주고, 없거나 정해지지 않으면 404", async () => {
    expect((await get("/addresses/1120011400-112003005011-0-83-21/location")).json).toEqual({ lat: 37.5446, lng: 127.0441 });
    expect((await get("/addresses/1120011500-112003100001-0-999-0/location")).status).toBe(404);
    expect((await get("/addresses/unknown/location")).json.code).toBe("ADDRESS_LOCATION_NOT_FOUND");
  });
});

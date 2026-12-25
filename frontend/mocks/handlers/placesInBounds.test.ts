import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, afterEach, beforeAll, describe, expect, it } from "vitest";
import { db, ME_ID } from "../db.ts";
import type { PlaceRow, SavedPlaceRow } from "../fixtures/types.ts";
import { createRouter } from "../router.ts";
import { placeRoutes } from "./places.ts";

/** GET /places(지도 범위 조회) mock이 백엔드와 같은 계약인지 확인합니다. */
describe("지도 범위 조회 mock", () => {
  let server: Server;
  let base: string;

  beforeAll(async () => {
    const router = createRouter(placeRoutes);
    server = createServer((req, res) => router(req, res));
    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", () => resolve()));
    base = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  });

  afterAll(async () => {
    await new Promise<void>((resolve, reject) => server.close((error) => (error ? reject(error) : resolve())));
  });

  /** 테스트에서 추가한 장소 · 저장. 같은 mock DB를 쓰는 다음 테스트에 남지 않게 지웁니다. */
  const PREFIX = "p-bounds-";
  afterEach(() => {
    db.places = db.places.filter((p) => !p.id.startsWith(PREFIX));
    db.savedPlaces = db.savedPlaces.filter((s) => !s.placeId.startsWith(PREFIX));
  });

  /** 다른 mock 장소가 없는 바다 위 좌표 */
  const add = (name: string, lng: number, lat: number) => {
    const place: PlaceRow = { ...db.places.find((p) => !p.isCustom && p.visibility === "PUBLIC")!, id: PREFIX + name, name, lng, lat };
    db.places.push(place);
    return place;
  };
  const save = (place: PlaceRow, ownerId: string) =>
    db.savedPlaces.push({ ...db.savedPlaces[0], id: `s-${place.id}`, ownerId, placeId: place.id, photo: null } as SavedPlaceRow);

  const get = async (query: Record<string, string>, path = "/places") => {
    const response = await fetch(`${base}/api/v1${path}?${new URLSearchParams(query)}`);
    return { status: response.status, json: await response.json() };
  };

  it("excludeSaved=true면 내가 저장한 장소를 묶음 개수와 목록에서 빼고, 남의 저장은 그대로 둔다", async () => {
    save(add("mine", 130.05, 35.05), ME_ID);
    save(add("other", 130.05, 35.05), "u-someone");
    add("nobody", 130.05, 35.05);
    const query = { bbox: "130,35,130.1,35.1", system: "true" };

    expect((await get(query)).json.clusters[0].count).toBe(3);
    expect((await get({ ...query, excludeSaved: "true" })).json.clusters[0].count).toBe(2);
    const list = await get({ ...query, excludeSaved: "true", cluster: "false" });
    expect(list.json.places.map((p: { id: string }) => p.id).sort()).toEqual([`${PREFIX}nobody`, `${PREFIX}other`]);
  });

  it("대표 장소는 칸마다 id 순으로 5곳까지, 저장한 장소를 빼고 돌려준다", async () => {
    for (const n of [7, 6, 5, 4, 3, 2, 1]) add(`r${n}`, 130.001, 35.011);
    save(db.places.find((p) => p.id === `${PREFIX}r1`)!, ME_ID);
    add("화면 밖 옆 칸", 130.02, 35.011);
    const { status, json } = await get({ bbox: "130.001,35.011,130.002,35.012", zoom: "12" }, "/places/representatives");
    expect(status).toBe(200);
    expect(json.cells.map((c: { places: { id: string }[] }) => c.places.map((p) => p.id.slice(PREFIX.length)))).toEqual([["r2", "r3", "r4", "r5", "r6"]]);
    expect(json.cells[0].places[0]).toMatchObject({ lat: 35.011, lng: 130.001, tier: 1 });
    expect((await get({ bbox: "130,35,130.01,35.01" }, "/places/representatives")).status).toBe(400);
  });

  it("zoom이 11~21 정수가 아니면 400", async () => {
    const query = { bbox: "130,35,130.01,35.01", system: "true" };
    expect((await get({ ...query, zoom: "15" })).status).toBe(200);
    for (const zoom of ["10", "22", "15.5", "abc"]) expect((await get({ ...query, zoom })).status).toBe(400);
  });
});

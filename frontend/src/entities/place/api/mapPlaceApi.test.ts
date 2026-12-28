import { afterEach, expect, it, vi } from "vitest";
import { placeApi } from "./placeApi";

const bounds = { west: 126.9, south: 37.4, east: 127, north: 37.5 };
const backendPlace = {
  id: "41aea52c-6cd0-4e81-8fcc-9140aaa98576", sourceType: "SYSTEM", name: "실제 장소", address: null,
  lat: 37.5, lng: 127, category: null,
};

afterEach(() => vi.unstubAllGlobals());

it("실제 지도 응답의 UUID와 좌표를 유지하고 상세·회원 값을 만들지 않습니다", async () => {
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () =>
    Response.json({ places: [backendPlace], clusters: [{ lat: 37.5, lng: 127, count: 2, bounds }] }));
  vi.stubGlobal("fetch", fetchMock);
  const result = await placeApi.inBounds(bounds, { category: "CAFE" });
  expect(result.places[0]).toEqual({
    publicSummary: true, id: backendPlace.id, name: "실제 장소", sourceType: "SYSTEM", address: null,
    location: { lat: 37.5, lng: 127 }, category: null,
  });
  expect(result.clusters[0]).toMatchObject({ count: 2, location: { lat: 37.5, lng: 127 }, bounds });
  const [path, query] = String(fetchMock.mock.calls[0][0]).split("?");
  expect(path).toBe("/api/v1/places");
  expect(Object.fromEntries(new URLSearchParams(query))).toEqual({ bbox: "126.9,37.4,127,37.5", category: "CAFE" });
  await placeApi.listInBounds(bounds, { category: null });
  expect(fetchMock.mock.calls[1][0]).toContain("cluster=false");
  await placeApi.inBounds(bounds, { category: null });
  expect(fetchMock.mock.calls[2][0]).not.toContain("_map");
});

it("저장한 장소를 빼는 조건과 줌은 정했을 때만 붙입니다", async () => {
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => Response.json({ places: [], clusters: [] }));
  vi.stubGlobal("fetch", fetchMock);
  const queryOf = (call: number) => Object.fromEntries(new URLSearchParams(String(fetchMock.mock.calls[call][0]).split("?")[1]));
  await placeApi.inBounds(bounds, { category: null, system: true, excludeSaved: true });
  await placeApi.listInBounds(bounds, { category: null, system: true, excludeSaved: true });
  await placeApi.inBounds(bounds, { category: null, system: true });
  await placeApi.inBounds(bounds, { category: null, system: true, zoom: 15 });
  expect(queryOf(0)).toEqual({ bbox: "126.9,37.4,127,37.5", system: "true", excludeSaved: "true" });
  expect(queryOf(1)).toEqual({ bbox: "126.9,37.4,127,37.5", system: "true", excludeSaved: "true", cluster: "false" });
  expect(queryOf(2)).toEqual({ bbox: "126.9,37.4,127,37.5", system: "true" });
  expect(queryOf(3)).toEqual({ bbox: "126.9,37.4,127,37.5", system: "true", zoom: "15" });
});

it("중첩 상세 계약에서 UUID, 저장 레코드와 영업시간을 그대로 받습니다", async () => {
  const place = { ...backendPlace, visibility: "PUBLIC", isCustom: false, imageUrl: "https://example.invalid/cover.png" };
  const body = { place, saved: null,
    weeklyHours: [{ dayOfWeek: 1, openTime: 1200, closeTime: 1500, closed: false }],
    hoursExceptions: [{ exceptionDate: "2026-12-25", openTime: null, closeTime: null, closed: true, note: null }] };
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => Response.json(body));
  vi.stubGlobal("fetch", fetchMock);
  const detail = await placeApi.detail(place.id);
  expect(fetchMock.mock.calls[0][0]).toBe("/api/v1/places/" + place.id);
  expect(detail).toMatchObject({ place: { id: place.id, imageUrl: place.imageUrl, location: { lat: place.lat, lng: place.lng } },
    saved: null, weeklyHours: body.weeklyHours, hoursExceptions: body.hoursExceptions, visits: null });
});

it("장소 검색은 지도 중심이 있으면 lat · lng를 붙이고, 없으면 검색어만 보냅니다 (#430)", async () => {
  const found = {
    id: "41aea52c-6cd0-4e81-8fcc-9140aaa98576", name: "스타벅스 강남", address: "서울 강남구", region: "역삼동",
    lat: 37.5, lng: 127.03, category: "CAFE", isCustom: false, visibility: "PUBLIC", description: null, imageUrl: null,
    businessHours: null,
  };
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () => Response.json([found]));
  vi.stubGlobal("fetch", fetchMock);

  const withCenter = await placeApi.search("스타벅스", { lat: 37.543, lng: 127.057 });
  const [path, query] = String(fetchMock.mock.calls[0][0]).split("?");
  expect(path).toBe("/api/v1/places/search");
  expect(Object.fromEntries(new URLSearchParams(query))).toEqual({ q: "스타벅스", lat: "37.543", lng: "127.057" });
  expect(withCenter[0]).toMatchObject({ id: found.id, name: "스타벅스 강남", location: { lat: 37.5, lng: 127.03 }, isCustom: false });

  await placeApi.search("스타벅스");
  expect(Object.fromEntries(new URLSearchParams(String(fetchMock.mock.calls[1][0]).split("?")[1]))).toEqual({ q: "스타벅스" });
});

it("대표 장소는 칸마다 후보의 순서와 등급을 유지하고, 공개 지도 장소로 바꿉니다", async () => {
  const { sourceType, ...candidate } = backendPlace;
  const fetchMock = vi.fn<typeof fetch>().mockImplementation(async () =>
    Response.json({ cells: [{ places: [{ ...candidate, tier: 1 }, { ...candidate, id: "b", tier: 2 }] }] }));
  vi.stubGlobal("fetch", fetchMock);

  const cells = await placeApi.representatives(bounds, { category: "CAFE", zoom: 14 });

  const [path, query] = String(fetchMock.mock.calls[0][0]).split("?");
  expect(path).toBe("/api/v1/places/representatives");
  expect(Object.fromEntries(new URLSearchParams(query))).toEqual({ bbox: "126.9,37.4,127,37.5", category: "CAFE", zoom: "14" });
  expect(cells.map((cell) => cell.map((c) => [c.place.id, c.tier]))).toEqual([[[backendPlace.id, 1], ["b", 2]]]);
  expect(cells[0][0].place).toMatchObject({ publicSummary: true, sourceType, location: { lat: 37.5, lng: 127 } });
});

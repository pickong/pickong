import { describe, expect, it } from "vitest";
import type { MapPlace, Place } from "@/entities/place";
import { groupComplexBuildings } from "./complexBuildings";
import { keepsPicked, nearbyToShow, showsSystemPlaces, SYSTEM_PLACE_MIN_ZOOM, type NearbyOptions, type NearbyToShow } from "./nearbyToShow";

const place = (id: string, category = "CAFE"): Place => ({ id, name: id, category }) as unknown as Place;

const nearby = [place("a"), place("b", "SHOP"), place("saved")];

const options = (overrides: Partial<NearbyOptions> = {}): NearbyOptions => ({
  mineOnly: false,
  savedPlaceIds: new Set(["saved"]),
  category: "ALL",
  picked: null,
  focus: null,
  ...overrides,
});

const ids = (result: Pick<NearbyToShow, "places">) => result.places.map((p) => p.id);

describe("nearbyToShow", () => {
  it("표시 범위가 내 장소만이면 게시물 · SYSTEM 장소를 모두 뺀다", () => {
    const result = nearbyToShow(nearby, [place("s1")], options({ mineOnly: true, picked: { place: place("a"), system: false } }));
    expect(result.places).toEqual([]);
  });

  it("검색에서 고른 장소는 내 장소만(컬렉션 선택 포함) · 다른 카테고리여도 보여 준다", () => {
    expect(ids(nearbyToShow(nearby, [place("s1")], options({ mineOnly: true, focus: place("x") })))).toEqual(["x"]);
    expect(ids(nearbyToShow([], [], options({ category: "SHOP", focus: place("x") })))).toEqual(["x"]);
  });

  it("그 밖에는 저장한 장소를 뺀 주변 장소를 보여 준다", () => {
    expect(ids(nearbyToShow(nearby, [], options()))).toEqual(["a", "b"]);
  });

  it("카테고리를 고르면 그 카테고리의 주변 장소만", () => {
    expect(ids(nearbyToShow(nearby, [], options({ category: "SHOP" })))).toEqual(["b"]);
  });

  it("고른 주변 장소와 검색에서 고른 장소는 조회 결과에 없어도 남긴다", () => {
    const result = nearbyToShow(nearby, [], options({ picked: { place: place("p"), system: false }, focus: place("f") }));
    expect(ids(result)).toEqual(["a", "b", "p", "f"]);
  });

  it("고른 장소가 이미 있거나 저장한 장소면 다시 넣지 않는다", () => {
    expect(ids(nearbyToShow(nearby, [], options({ picked: { place: place("a"), system: false }, focus: place("saved") })))).toEqual(["a", "b"]);
  });

  it("SYSTEM 장소는 게시물 장소와 함께 보여 주고, 저장 · 카테고리 조건을 똑같이 적용한다", () => {
    const system = [place("s1"), place("s2", "SHOP"), place("saved")];
    const result = nearbyToShow(nearby, system, options());
    expect(ids(result)).toEqual(["a", "b", "s1", "s2"]);
    expect(ids(nearbyToShow(nearby, system, options({ category: "SHOP" })))).toEqual(["b", "s2"]);
    expect(nearbyToShow(nearby, system, options({ mineOnly: true })).places).toEqual([]);
  });

  it("고른 장소가 SYSTEM 장소에 있으면 다시 넣지 않는다", () => {
    expect(ids(nearbyToShow(nearby, [place("s1")], options({ picked: { place: place("s1"), system: true } })))).toEqual(["a", "b", "s1"]);
  });

  it("SYSTEM 장소 id를 따로 알려 주고, 저장 · 카테고리로 뺀 장소는 넣지 않는다", () => {
    const system = [place("s1"), place("s2", "SHOP"), place("saved")];
    expect([...nearbyToShow(nearby, system, options()).systemIds]).toEqual(["s1", "s2"]);
    expect([...nearbyToShow(nearby, system, options({ category: "SHOP" })).systemIds]).toEqual(["s2"]);
    expect(nearbyToShow(nearby, system, options({ mineOnly: true })).systemIds.size).toBe(0);
  });

  it("축소해 SYSTEM 목록에서 빠져도 고를 때 SYSTEM이던 장소는 SYSTEM으로 남긴다", () => {
    const kept = nearbyToShow(nearby, [], options({ picked: { place: place("s1"), system: true } }));
    expect(ids(kept)).toContain("s1");
    expect(kept.systemIds.has("s1")).toBe(true);
    const plain = nearbyToShow(nearby, [], options({ picked: { place: place("p"), system: false } }));
    expect(plain.systemIds.has("p")).toBe(false);
  });

  it("게시물에 올라간 SYSTEM 장소는 게시물 장소로 한 번만 보여 준다", () => {
    const result = nearbyToShow(nearby, [place("a"), place("s1")], options());
    expect(ids(result)).toEqual(["a", "b", "s1"]);
    expect([...result.systemIds]).toEqual(["s1"]);
  });

  it("좌표와 주소가 같아도 id가 다르면 다른 장소로 모두 보여 준다", () => {
    const at = (id: string) => ({ ...place(id), address: "서울 성동구 1", location: { lat: 37.5, lng: 127 } });
    const result = nearbyToShow([at("a")], [at("s1")], options());
    expect(ids(result)).toEqual(["a", "s1"]);
  });

  it("게시물 장소로 그리던 곳을 고르면 SYSTEM으로 바뀌지 않는다", () => {
    const result = nearbyToShow(nearby, [place("a")], options({ picked: { place: place("a"), system: false } }));
    expect(ids(result)).toEqual(["a", "b"]);
    expect(result.systemIds.has("a")).toBe(false);
  });

  it("같은 장소가 두 조회에 모두 있어도 복합 건물로 묶이지 않는다", () => {
    const one = { ...place("a"), address: "서울 성동구 1", location: { lat: 37.5, lng: 127 } };
    const result = nearbyToShow([one], [one], options());
    const { singles, buildings } = groupComplexBuildings(result.places);
    expect(buildings).toEqual([]);
    expect(singles.map((p) => p.id)).toEqual(["a"]);
  });

  it("조회 결과를 바꾸지 않는다", () => {
    nearbyToShow(nearby, [], options({ picked: { place: place("p"), system: false } }));
    expect(nearby.map((p) => p.id)).toEqual(["a", "b", "saved"]);
  });
});

describe("showsSystemPlaces", () => {
  it(`줌 ${SYSTEM_PLACE_MIN_ZOOM} 이상에서만 SYSTEM 장소를 그린다`, () => {
    expect(showsSystemPlaces(SYSTEM_PLACE_MIN_ZOOM - 1)).toBe(false);
    expect(showsSystemPlaces(SYSTEM_PLACE_MIN_ZOOM - 0.5)).toBe(false);
    expect(showsSystemPlaces(SYSTEM_PLACE_MIN_ZOOM)).toBe(true);
    expect(showsSystemPlaces(SYSTEM_PLACE_MIN_ZOOM + 3)).toBe(true);
  });
});

describe("keepsPicked", () => {
  const open = { id: "p", publicSummary: true } as unknown as MapPlace;

  it("공개 지도 장소는 그 장소를 가져온 조회 결과가 그대로인 동안만 둔다", () => {
    expect(keepsPicked(open, 1, { isEnabled: true, dataUpdatedAt: 1 })).toBe(true);
    expect(keepsPicked(open, 1, { isEnabled: true, dataUpdatedAt: 2 })).toBe(false);
  });

  it("화면이 넓어 조회하지 않는 동안에는 비교할 새 목록이 없으므로 둔다", () => {
    expect(keepsPicked(open, 1, { isEnabled: false, dataUpdatedAt: 0 })).toBe(true);
  });

  it("상세 정보를 가진 장소는 다시 불러와도 둔다", () => {
    expect(keepsPicked(place("a"), 1, { isEnabled: true, dataUpdatedAt: 2 })).toBe(true);
  });
});

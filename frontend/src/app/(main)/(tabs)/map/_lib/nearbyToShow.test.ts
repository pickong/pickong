import { describe, expect, it } from "vitest";
import type { Place, PlaceCluster, PlacesInBounds } from "@/entities/place";
import { groupComplexBuildings } from "./complexBuildings";
import { nearbyToShow, showsSystemPlaces, SYSTEM_PLACE_MIN_ZOOM, type NearbyOptions } from "./nearbyToShow";

const place = (id: string, category = "CAFE"): Place => ({ id, name: id, category }) as unknown as Place;

const cluster = { id: "c", location: { lat: 37.5, lng: 127 }, count: 12 } as unknown as PlaceCluster;

const nearby: PlacesInBounds = { places: [place("a"), place("b", "SHOP"), place("saved")], clusters: [cluster] };

const options = (overrides: Partial<NearbyOptions> = {}): NearbyOptions => ({
  mineOnly: false,
  savedPlaceIds: new Set(["saved"]),
  category: "ALL",
  picked: null,
  focus: null,
  ...overrides,
});

const ids = (result: PlacesInBounds) => result.places.map((p) => p.id);

describe("nearbyToShow", () => {
  it("표시 범위가 내 장소만이면 게시물 · SYSTEM 장소와 묶음을 모두 뺀다", () => {
    const result = nearbyToShow(nearby, [], options({ mineOnly: true, picked: { place: place("a"), system: false }, focus: place("x") }));
    expect(result.places).toEqual([]);
    expect(result.clusters).toEqual([]);
  });

  it("그 밖에는 저장한 장소를 뺀 주변 장소와 묶음을 보여 준다", () => {
    const result = nearbyToShow(nearby, [], options());
    expect(ids(result)).toEqual(["a", "b"]);
    expect(result.clusters).toEqual([cluster]);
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

  it("SYSTEM 장소는 묶지 않은 점으로 함께 보여 주고, 저장 · 카테고리 조건을 똑같이 적용한다", () => {
    const system = [place("s1"), place("s2", "SHOP"), place("saved")];
    const result = nearbyToShow(nearby, system, options());
    expect(ids(result)).toEqual(["a", "b", "s1", "s2"]);
    expect(result.clusters).toEqual([cluster]);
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
    const result = nearbyToShow({ places: [at("a")], clusters: [] }, [at("s1")], options());
    expect(ids(result)).toEqual(["a", "s1"]);
  });

  it("게시물 장소로 그리던 곳을 고르면 SYSTEM으로 바뀌지 않는다", () => {
    const result = nearbyToShow(nearby, [place("a")], options({ picked: { place: place("a"), system: false } }));
    expect(ids(result)).toEqual(["a", "b"]);
    expect(result.systemIds.has("a")).toBe(false);
  });

  it("같은 장소가 두 조회에 모두 있어도 복합 건물로 묶이지 않는다", () => {
    const one = { ...place("a"), address: "서울 성동구 1", location: { lat: 37.5, lng: 127 } };
    const result = nearbyToShow({ places: [one], clusters: [] }, [one], options());
    const { singles, buildings } = groupComplexBuildings(result.places);
    expect(buildings).toEqual([]);
    expect(singles.map((p) => p.id)).toEqual(["a"]);
  });

  it("조회 결과를 바꾸지 않는다", () => {
    nearbyToShow(nearby, [], options({ picked: { place: place("p"), system: false } }));
    expect(ids(nearby)).toEqual(["a", "b", "saved"]);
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

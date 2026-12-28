import { describe, expect, it } from "vitest";
import type { SavedPlace } from "@/entities/place";
import { EMPTY_FILTER, filterSavedPlaces, isCollectionSelected, withPickedPlace } from "./filterSavedPlaces";

const sp = (id: string, category: string, collectionIds: string[], visitStatus = "WANT_TO_GO"): SavedPlace =>
  ({
    id,
    place: { id, name: id === "a" ? "카페 온유" : "소품샵 모모", region: "성수동", address: "", category },
    collectionIds,
    visitStatus,
  }) as unknown as SavedPlace;

const list = [sp("a", "CAFE", ["c1"]), sp("b", "SHOP", [], "VISITED")];

describe("filterSavedPlaces", () => {
  it("조건이 없으면 전부", () => expect(filterSavedPlaces(list, EMPTY_FILTER)).toHaveLength(2));
  it("검색어는 띄어쓰기를 무시한다", () =>
    expect(filterSavedPlaces(list, { ...EMPTY_FILTER, query: "카페온" }).map((s) => s.id)).toEqual(["a"]));
  it("컬렉션 · 카테고리 · 방문 상태로 거른다", () => {
    expect(filterSavedPlaces(list, { ...EMPTY_FILTER, collectionId: "c1" }).map((s) => s.id)).toEqual(["a"]);
    expect(filterSavedPlaces(list, { ...EMPTY_FILTER, collectionId: "NONE" }).map((s) => s.id)).toEqual(["b"]);
    expect(filterSavedPlaces(list, { ...EMPTY_FILTER, category: "SHOP" }).map((s) => s.id)).toEqual(["b"]);
    expect(filterSavedPlaces(list, { ...EMPTY_FILTER, visit: "VISITED" }).map((s) => s.id)).toEqual(["b"]);
  });
});

describe("isCollectionSelected", () => {
  it("전체 · 컬렉션 없음이 아니면 컬렉션 하나를 고른 것", () => {
    expect(isCollectionSelected("ALL")).toBe(false);
    expect(isCollectionSelected("NONE")).toBe(false);
    expect(isCollectionSelected("c1")).toBe(true);
  });
});

describe("withPickedPlace", () => {
  const cafes = list.slice(0, 1);

  it("검색에서 고른 저장 장소가 필터로 빠졌으면 더한다", () => {
    expect(withPickedPlace(cafes, list, "b").map((s) => s.id)).toEqual(["a", "b"]);
  });

  it("이미 있거나, 고른 곳이 없거나, 저장하지 않은 곳이면 그대로 둔다", () => {
    for (const picked of ["a", null, "x"]) expect(withPickedPlace(cafes, list, picked)).toBe(cafes);
  });
});

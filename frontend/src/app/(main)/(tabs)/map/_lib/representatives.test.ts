import { describe, expect, it } from "vitest";
import type { MapPlace, PlaceCandidate } from "@/entities/place";
import { orderCandidates, sameIds, type RepresentativeOptions } from "./representatives";

const bounds = { west: 127, south: 37, east: 127.1, north: 37.1 };
const candidate = (id: string, { lng = 127.05, tier = 1 } = {}): PlaceCandidate => ({
  place: { id, name: id, location: { lat: 37.05, lng } } as unknown as MapPlace,
  tier,
});
const OUTSIDE = { lng: 127.2 };

/** 칸마다 첫 번째 장소. 겹치지 않으면 화면에 그리는 곳입니다 */
const first = (cells: PlaceCandidate[][], options: Partial<RepresentativeOptions> = {}) =>
  cells.flatMap((cell) => orderCandidates(cell, { bounds, usable: () => true, shown: new Set(), ...options }).slice(0, 1));
const pick = (cells: PlaceCandidate[][], options: Partial<RepresentativeOptions> = {}) =>
  first(cells, options).map((p) => p.id);

describe("orderCandidates", () => {
  it("칸마다 순서가 가장 앞선 화면 안 후보를 고른다", () => {
    expect(pick([[candidate("a"), candidate("b")], [candidate("c", OUTSIDE), candidate("d")]])).toEqual(["a", "d"]);
  });

  it("보이던 장소가 아직 화면 안 후보면 앞선 후보가 화면에 들어와도 그대로 둔다", () => {
    const cell = [candidate("a"), candidate("b"), candidate("c")];
    expect(pick([cell], { shown: new Set(["b"]) })).toEqual(["b"]);
  });

  it("보이던 장소가 화면 밖으로 나가거나 후보에서 빠지면 다음 순서로 바꾼다", () => {
    expect(pick([[candidate("a", OUTSIDE), candidate("b")]], { shown: new Set(["a"]) })).toEqual(["b"]);
    expect(pick([[candidate("b")]], { shown: new Set(["a"]) })).toEqual(["b"]);
  });

  it("저장하거나 게시물 핀으로 그리는 장소는 건너뛰고, 쓸 후보가 없는 칸은 비운다", () => {
    const cells = [[candidate("saved"), candidate("b")], [candidate("feed")]];
    const usable = (p: MapPlace) => p.id !== "saved" && p.id !== "feed";
    expect(pick(cells, { usable, shown: new Set(["saved", "feed"]) })).toEqual(["b"]);
  });

  it("보이던 장소보다 높은 등급의 후보가 화면 안에 있으면 유지하지 않는다", () => {
    const cell = [candidate("important", { tier: 1 }), candidate("retail", { tier: 4 })];
    expect(pick([cell], { shown: new Set(["retail"]) })).toEqual(["important"]);
    // 높은 등급이 화면 밖이면 보이던 곳을 둡니다
    expect(pick([[candidate("important", OUTSIDE), candidate("retail", { tier: 4 })]], { shown: new Set(["retail"]) })).toEqual(["retail"]);
  });

  it("저장을 취소하면 저장 핀이던 장소가 그동안 대신 보이던 장소보다 먼저 돌아온다", () => {
    const cell = [candidate("saved"), candidate("instead")];
    expect(pick([cell], { usable: (p) => p.id !== "saved", shown: new Set(["saved"]) })).toEqual(["instead"]);
    expect(pick([cell], { shown: new Set(["saved", "instead"]) })).toEqual(["saved"]);
  });

  it("화면 안에 후보가 없으면 화면 바로 밖의 첫 후보를 그린다", () => {
    expect(pick([[candidate("a", OUTSIDE), candidate("b", OUTSIDE)]])).toEqual(["a"]);
  });

  it("축소해 여러 곳이 한 칸이 되면 보이던 곳 중 순서가 앞선 하나만 남긴다", () => {
    expect(pick([[candidate("a"), candidate("b"), candidate("c")]], { shown: new Set(["c", "b"]) })).toEqual(["b"]);
  });

  it("고른 결과를 기억해 다시 골라도 같다", () => {
    const cells = [[candidate("a", OUTSIDE), candidate("b"), candidate("c")], [candidate("d"), candidate("e")]];
    const before = first(cells, { shown: new Set(["c"]) });
    expect(first(cells, { shown: new Set(before.map((p) => p.id)) })).toEqual(before);
  });
});

it("sameIds: 순서와 관계없이 같은 id들인지", () => {
  expect(sameIds(new Set(["a", "b"]), new Set(["b", "a"]))).toBe(true);
  expect(sameIds(new Set(["a", "b"]), new Set(["a"]))).toBe(false);
  expect(sameIds(new Set(["a"]), new Set(["b"]))).toBe(false);
});

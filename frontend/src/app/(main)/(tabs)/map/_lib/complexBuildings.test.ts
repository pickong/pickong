import { describe, expect, it } from "vitest";
import type { MapPlace } from "@/entities/place";
import { distanceMeters } from "@/shared/lib/geo";
import { buildingOf, filterBuildingPlaces, groupComplexBuildings, SAME_BUILDING_METERS } from "./complexBuildings";

const place = (id: string, address: string | null, lat = 37.5, lng = 127): MapPlace =>
  ({ publicSummary: true, id, name: id, address, location: { lat, lng }, category: "CAFE", sourceType: "SYSTEM" }) as MapPlace;

/** 위도 차이로 약 m미터 북쪽 (1도 ≈ 111,195m) */
const north = (m: number) => 37.5 + m / 111_195;
const ids = (list: MapPlace[]) => list.map((p) => p.id).sort();

describe("groupComplexBuildings", () => {
  it("같은 주소에서 좌표가 같거나 10m 이내면 한 건물로 묶는다 (서울숲에이원: 7m 떨어진 두 좌표)", () => {
    const address = "서울특별시 성동구 상원12길 34";
    const list = [
      ...["a", "b", "c", "d"].map((id) => place(id, address, north(7))),
      ...["e", "f", "g", "h", "i", "j", "k"].map((id) => place(id, address)),
    ];
    const { singles, buildings } = groupComplexBuildings(list);
    expect(singles).toEqual([]);
    expect(buildings).toHaveLength(1);
    expect(buildings[0].places).toHaveLength(11);
    expect(buildings[0].address).toBe(address);
  });

  it("같은 주소라도 10m보다 멀면 다른 건물로 둔다 (단지형 주소)", () => {
    const { singles, buildings } = groupComplexBuildings([
      place("a", "올림픽로35길 104"),
      place("b", "올림픽로35길 104"),
      place("c", "올림픽로35길 104", north(SAME_BUILDING_METERS + 5)),
    ]);
    expect(buildings).toHaveLength(1);
    expect(ids(buildings[0].places)).toEqual(["a", "b"]);
    expect(ids(singles)).toEqual(["c"]);
  });

  it("10m 이내로 이어지면 끝과 끝이 10m보다 멀어도 한 건물이다", () => {
    const { buildings } = groupComplexBuildings([
      place("a", "주소"),
      place("b", "주소", north(8)),
      place("c", "주소", north(16)),
    ]);
    expect(buildings).toHaveLength(1);
    expect(ids(buildings[0].places)).toEqual(["a", "b", "c"]);
  });

  it("핀은 서로 다른 좌표들의 중심에 그린다 (한 좌표에 몰려도 쏠리지 않음)", () => {
    const { buildings } = groupComplexBuildings([
      place("a", "주소"),
      place("b", "주소"),
      place("c", "주소"),
      place("d", "주소", north(6)),
    ]);
    const center = buildings[0].location;
    expect(distanceMeters(center, { lat: 37.5, lng: 127 })).toBeCloseTo(3, 0);
  });

  it("좌표가 같아도 주소가 다르면 묶지 않는다", () => {
    const { buildings } = groupComplexBuildings([place("a", "소공로 36-13"), place("b", "소공로6길 13-7")]);
    expect(buildings).toEqual([]);
  });

  it("주소가 없는 장소는 묶지 않고, 앞뒤 공백은 무시한다", () => {
    const { singles, buildings } = groupComplexBuildings([place("a", null), place("b", null), place("c", " 문정로 96 "), place("d", "문정로 96")]);
    expect(ids(singles)).toEqual(["a", "b"]);
    expect(ids(buildings[0].places)).toEqual(["c", "d"]);
  });

  it("같은 장소들이면 순서가 달라도 같은 id이고, buildingOf로 장소의 건물을 찾는다", () => {
    const first = groupComplexBuildings([place("a", "문정로 96"), place("b", "문정로 96", north(3))]).buildings[0];
    const again = groupComplexBuildings([place("b", "문정로 96", north(3)), place("x", "다른 곳"), place("a", "문정로 96")]).buildings[0];
    expect(again.id).toBe(first.id);
    expect(buildingOf([first], "b")).toBe(first);
    expect(buildingOf([first], "z")).toBeNull();
  });
});

describe("groupComplexBuildings의 keepSingle", () => {
  it("대표 장소는 같은 건물에 다른 장소가 있어도 묶지 않고, 나머지끼리는 묶는다", () => {
    const list = ["rep1", "rep2", "feed1", "feed2"].map((id) => place(id, "문정로 96"));
    const { singles, buildings } = groupComplexBuildings(list, new Set(["rep1", "rep2"]));
    expect(ids(singles)).toEqual(["rep1", "rep2"]);
    expect(buildings.map((b) => ids(b.places))).toEqual([["feed1", "feed2"]]);
  });
});

describe("filterBuildingPlaces", () => {
  const named = (id: string, name: string, category: string | null) => ({ ...place(id, "문정로 96"), name, category }) as MapPlace;
  const list = [named("a", "Blue Bottle", "CAFE"), named("b", "을지면옥", "RESTAURANT"), named("c", "카페 노티드", "SHOP")];
  const found = (query: string) => filterBuildingPlaces(list, query).map((p) => p.id);

  it("검색어가 비었거나 공백뿐이면 전체를 받은 순서대로 돌려준다", () => {
    expect(found("")).toEqual(["a", "b", "c"]);
    expect(found("   ")).toEqual(["a", "b", "c"]);
  });

  it("이름이나 카테고리 이름에 검색어가 들어 있으면 찾는다 (순서 유지)", () => {
    expect(found("면옥")).toEqual(["b"]);
    expect(found("카페")).toEqual(["a", "c"]);
    expect(found("식당")).toEqual(["b"]);
  });

  it("대소문자와 앞뒤 공백은 무시한다", () => {
    expect(found("  blue BOTTLE ")).toEqual(["a"]);
  });

  it("주소로는 찾지 않고, 맞는 장소가 없으면 빈 목록이다", () => {
    expect(found("문정로")).toEqual([]);
    expect(found("없는 가게")).toEqual([]);
  });
});

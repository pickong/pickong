import { readFileSync } from "node:fs";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DEFAULT_SYSTEM_PIN_COLORS, SYSTEM_PIN_PALETTE, type MapPlace } from "@/entities/place";
import type { MapMarker } from "@/shared/map";
import { poiSpacing } from "./poiDensity";
import { poiTitle } from "./poiDesign";
import { densityOf, individualSlots, layoutPoiLayer, poiColorToken, previousPlacement, representativeSlots, toPoiMarker } from "./poiLayer";
import { pixelView } from "./poiLayout";

const place = (id: string, lat: number, lng: number) => ({ id, name: `가게 ${id}`, category: "CAFE", location: { lat, lng } }) as MapPlace;
/** 성수역 주변, 줌 13에서 약 480x590px */
const bounds = { west: 127.0319, east: 127.0731, south: 37.5245, north: 37.5647 };

beforeEach(() => void vi.stubEnv("NEXT_PUBLIC_NAVER_MAP_GL", "1"));
afterEach(() => void vi.unstubAllEnvs());

describe("poiLayer", () => {
  it("줌과 범위로 화면 크기를 되돌린다", () => {
    const view = pixelView(bounds, 13);
    expect(view.width).toBeCloseTo(480, 0);
    expect(view.toPixel({ lat: bounds.north, lng: bounds.west })).toEqual({ x: 0, y: 0 });
  });

  it("저장 핀 자리에 있는 SYSTEM 장소는 양보하고 같은 칸의 다음 후보를 그린다", () => {
    const [a, b] = [place("a", 37.545, 127.05), place("b", 37.545, 127.055)];
    const slots = representativeSlots([[a, b].map((p) => ({ place: p, tier: 1 }))], 13, { bounds, usable: () => true, shown: new Set() });
    const saved: MapMarker = { id: "saved", position: { lat: 37.5448, lng: 127.05 }, tone: "primary" };
    const layout = (fixed: MapMarker[]) => layoutPoiLayer(slots, {
      bounds, zoom: 13, fixed, selectedId: null, previous: new Map(), labelWidth: () => 40, density: { spacing: 32 },
    }).map((p) => p.item.id);
    expect(layout([])).toEqual(["poi:a"]);
    expect(layout([saved])).toEqual(["poi:b"]);
  });

  it("놓는 순서는 지도를 옮겨도 같다", () => {
    const cells = [[{ place: place("a", 37.545, 127.05), tier: 1 }], [{ place: place("b", 37.53, 127.06), tier: 1 }]];
    const orders = (east: number) => representativeSlots(cells, 13, { bounds: { ...bounds, east }, usable: () => true, shown: new Set() }).map((s) => s.order);
    expect(orders(127.0731)).toEqual(orders(127.055));
  });

  it("같은 칸의 장소는 다른 칸이 한 곳씩 놓인 뒤에 놓는다", () => {
    const same = [place("a", 37.545, 127.05), place("b", 37.545, 127.05)];
    const [first, second, other] = individualSlots([...same, place("c", 37.53, 127.06)], [], 17, new Set());
    expect(second.order).toBeGreaterThan(Math.max(first.order, other.order));
  });

  it("복합 건물은 보이던 장소의 이름과 나머지 수를 쓴다", () => {
    const places = [place("a", 37.5, 127), { ...place("b", 37.5, 127), name: "아주 긴 가게 이름" }];
    const title = (shown: string[]) => individualSlots([], [{ id: "x", address: "x", location: places[0].location, places }], 17, new Set(shown))[0].candidates[0].title;
    expect([title([]), title(["b"])]).toEqual(["가게 a +1", "아주 긴 가… +1"]);
  });

  it("보이던 장소가 든 복합 건물은 보이던 것으로 본다", () => {
    const building = (id: string, ...places: MapPlace[]) => ({ id, address: id, location: places[0].location, places });
    const [a, b] = [place("a", 37.545, 127.05), place("b", 37.545, 127.05)];
    const previous = previousPlacement(new Set(["a"]), [], [building("x", a), building("y", b)]);
    expect([...previous.keys()]).toEqual(["poi:a", "building:x"]);
  });

  it("회원이 고를 수 있는 핀 색마다 차분한 색이 있다", () => {
    const css = readFileSync("src/app/globals.css", "utf8");
    for (const { colorToken } of Object.values(SYSTEM_PIN_PALETTE)) expect(css).toContain(`${poiColorToken(colorToken)}:`);
    const marker = toPoiMarker({ item: { id: "poi:a", position: { lat: 1, lng: 1 }, title: "a", place: place("a", 1, 1) }, side: null }, { ...DEFAULT_SYSTEM_PIN_COLORS, CAFE: "TEAL" }, poiTitle("balanced"));
    expect(marker).toMatchObject({ tone: "symbol", titleStyle: "regular", appearance: { colorToken: "--color-poi-teal" } });
    expect(marker.appearance).not.toHaveProperty("titleColorToken");
  });

  it("D-2 · D-3은 아이콘 색을 두고 이름 색만 바꾸며, 배치 간격은 D-1과 같다", () => {
    const placed = { item: { id: "poi:a", position: { lat: 1, lng: 1 }, title: "a", place: place("a", 1, 1) }, side: null };
    const marker = (design: "balanced-dark" | "balanced-strong") => toPoiMarker(placed, DEFAULT_SYSTEM_PIN_COLORS, poiTitle(design));
    const appearance = { colorToken: "--color-poi-brown", titleColorToken: "--color-poi-title-brown" };
    expect(marker("balanced-dark")).toMatchObject({ titleStyle: "regular", appearance });
    expect(marker("balanced-strong")).toMatchObject({ titleStyle: "strong", appearance });
    for (let zoom = 12; zoom < 19; zoom++) expect(densityOf("balanced-strong", zoom)).toEqual(densityOf("balanced", zoom));
  });

  it("한 단계 확대해도 보이던 장소가 간격 때문에 빠지지 않는다", () => {
    for (const density of ["sparse", "balanced"] as const)
      for (let zoom = 12; zoom < 20; zoom++) expect(poiSpacing(density, zoom + 1)).toBeLessThanOrEqual(poiSpacing(density, zoom) * 2);
  });

  it("balanced는 줌 12~15에서만 sparse보다 촘촘하다", () => {
    const closer = [12, 13, 14, 15, 16, 17, 18].filter((zoom) => poiSpacing("balanced", zoom) < poiSpacing("sparse", zoom));
    expect(closer).toEqual([12, 13, 14, 15]);
  });
});

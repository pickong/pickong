import { describe, expect, it } from "vitest";
import { SYMBOL_ICON_BOX, symbolTitleBox, type MarkerTitleSide, type PixelBox } from "@/shared/map";
import { boxesOverlap, crossesEdge, layoutPois, moveBox, type PlacedPoi, type PoiItem, type PoiLayoutOptions, type PoiSlot } from "./poiLayout";

/** 좌표 1을 1px로 봅니다. 화면은 400x400 */
const view = { width: 400, height: 400, toPixel: (p: { lat: number; lng: number }) => ({ x: p.lng, y: p.lat }) };
const bounds = { west: 0, east: 400, south: 0, north: 400 };
const item = (id: string, x: number, y: number): PoiItem => ({ id, position: { lng: x, lat: y }, title: "이름" });
const slot = (order: number, ...candidates: PoiItem[]): PoiSlot<PoiItem> => ({ order, candidates });
const options = (more: Partial<PoiLayoutOptions> = {}): PoiLayoutOptions =>
  ({ view, bounds, obstacles: [], controls: [], previous: new Map(), spacing: 32, labelWidth: () => 40, ...more });
const result = (placed: PlacedPoi<PoiItem>[]) => Object.fromEntries(placed.map((p) => [p.item.id, p.side]));
const box = (left: number, top: number, right: number, bottom: number): PixelBox => ({ left, top, right, bottom });

describe("layoutPois", () => {
  it("자리가 넉넉하면 이름표를 오른쪽에 둔다", () => {
    expect(result(layoutPois([slot(0, item("a", 100, 100)), slot(1, item("b", 300, 300))], options()))).toEqual({ a: "right", b: "right" });
  });

  it("오른쪽이 막히면 왼쪽 · 위 · 아래 순서로 옮기고, 모두 막히면 아이콘만 둔다", () => {
    const at = [slot(0, item("a", 100, 100))];
    const right = box(112, 96, 150, 104);
    const left = box(50, 96, 88, 104);
    const top = box(80, 70, 120, 88);
    const bottom = box(80, 112, 120, 130);
    expect(result(layoutPois(at, options({ obstacles: [right] })))).toEqual({ a: "left" });
    expect(result(layoutPois(at, options({ obstacles: [right, left] })))).toEqual({ a: "top" });
    expect(result(layoutPois(at, options({ obstacles: [right, left, top] })))).toEqual({ a: "bottom" });
    expect(result(layoutPois(at, options({ obstacles: [right, left, top, bottom] })))).toEqual({ a: null });
  });

  it("아이콘이 저장 핀과 겹치면 같은 칸의 다음 후보를, 없으면 그리지 않는다", () => {
    const pin = [box(86, 86, 114, 114)];
    expect(result(layoutPois([slot(0, item("a", 100, 100), item("b", 200, 100))], options({ obstacles: pin })))).toEqual({ b: "right" });
    expect(layoutPois([slot(0, item("a", 100, 100))], options({ obstacles: pin }))).toEqual([]);
  });

  it("화면 끝과 버튼에 걸리는 이름표는 다른 쪽으로 옮긴다", () => {
    expect(result(layoutPois([slot(0, item("a", 370, 100))], options()))).toEqual({ a: "left" });
    expect(result(layoutPois([slot(0, item("a", 100, 100))], options({ controls: [box(120, 80, 150, 120)] })))).toEqual({ a: "left" });
  });

  it("보이던 장소와 이름표 자리를 먼저 지킨다", () => {
    const slots = [slot(0, item("new", 110, 100)), slot(1, item("old", 100, 100))];
    expect(result(layoutPois(slots, options({ previous: new Map([["old", "left"]]) })))).toEqual({ old: "left" });
  });

  it("간격과 개수 제한. 화면 밖 장소는 개수에 세지 않는다", () => {
    const row = [0, 1, 2, 3].map((i) => slot(i, item(`p${i}`, 50 + i * 50, 100)));
    expect(Object.keys(result(layoutPois(row, options({ spacing: 90 }))))).toEqual(["p0", "p2"]);
    expect(Object.keys(result(layoutPois([slot(-1, item("out", 500, 100)), ...row], options({ limit: 1 }))))).toEqual(["out", "p0"]);
  });

  it.each(["regular", "strong"] as const)("빽빽해도 아무것도 겹치지 않고, 결과를 넣어 다시 계산하면 같다 (%s)", (titleStyle) => {
    let seed = 7;
    const random = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
    for (let round = 0; round < 60; round++) {
      const slots = Array.from({ length: 80 }, (_, i) =>
        slot(random(), ...Array.from({ length: 3 }, (_, j) => item(`${i}-${j}`, random() * 480 - 40, random() * 480 - 40))));
      const obstacles = Array.from({ length: 8 }, () => moveBox(box(-14, -28, 14, 0), random() * 400, random() * 400));
      const o = options({ obstacles, spacing: 32 + random() * 40, limit: round % 2 ? 15 : undefined, labelWidth: () => 60, titleStyle });
      const placed = layoutPois(slots, o);
      const boxes = placed.map(({ item: { position: p }, side }) => ({
        icon: moveBox(SYMBOL_ICON_BOX, p.lng, p.lat),
        title: side && moveBox(symbolTitleBox(60, side, titleStyle), p.lng, p.lat),
      }));
      boxes.forEach((a, i) => {
        expect(obstacles.some((b) => boxesOverlap(a.icon, b) || (a.title && boxesOverlap(a.title, b)))).toBe(false);
        if (a.title) expect(crossesEdge(a.title, view)).toBe(false);
        boxes.forEach((b, j) => {
          if (a.title && boxesOverlap(a.title, b.icon)) throw new Error("이름표와 아이콘이 겹침");
          if (i !== j && (boxesOverlap(a.icon, b.icon) || (a.title && b.title && boxesOverlap(a.title, b.title)))) throw new Error("겹침");
        });
      });
      const previous = new Map<string, MarkerTitleSide | null>(placed.map((p) => [p.item.id, p.side]));
      const visibleFirst = slots.map((s) => {
        const kept = s.candidates.find((c) => previous.has(c.id));
        return kept ? { ...s, candidates: [kept, ...s.candidates.filter((c) => c !== kept)] } : s;
      });
      expect(result(layoutPois(visibleFirst, { ...o, previous }))).toEqual(result(placed));
    }
  });
});

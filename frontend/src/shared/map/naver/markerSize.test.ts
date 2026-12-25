import { Coffee } from "lucide-react";
import { describe, expect, it } from "vitest";
import type { MapMarker } from "../types";
import { planMarkers } from "./markerDiff";
import { markerBoxes, markerIconBox } from "./markerSize";

const base: MapMarker = { id: "a", position: { lat: 37.5, lng: 127 }, title: "이름", appearance: { colorToken: "--color-pin-brown", icon: Coffee } };
const plan = (m: Partial<MapMarker>, selected = false) => planMarkers([{ ...base, ...m }], selected ? "a" : null)[0];
const boxOf = (m: Partial<MapMarker>, selected = false) => Object.values(markerIconBox(plan(m, selected)));

describe("markerSize", () => {
  it("모습별 크기와 기준점: 점 · 원은 가운데, 핀은 아래 끝", () => {
    expect(boxOf({ tone: "place" })).toEqual([24, 12, 12]);
    expect(boxOf({ tone: "place" }, true)).toEqual([32, 16, 16]);
    expect(boxOf({ tone: "poi" })).toEqual([12, 6, 6]);
    expect(boxOf({ tone: "cluster", label: "12" })).toEqual([32, 16, 16]);
    expect(boxOf({ tone: "primary" })).toEqual([28, 14, 28]);
    expect(boxOf({ tone: "muted" }, true)).toEqual([36, 18, 36]);
  });

  it("이름표가 없거나 이름이 짧거나 길어도 아이콘은 같은 자리에 있다", () => {
    for (const tone of ["place", "poi", "primary", "muted", "fixed"] as const) {
      const icons = [undefined, "가", "아주 아주 아주 긴 장소 이름"].map((title) => {
        const p = plan({ tone, title, alwaysShowTitle: true });
        expect(p.showTitle).toBe(!!title);
        return [markerIconBox(p), markerBoxes(p, (text) => text.length * 10).icon];
      });
      expect(icons[1]).toEqual(icons[0]);
      expect(icons[2]).toEqual(icons[0]);
    }
  });

  it("이름표는 아이콘 가운데 아래에 놓인다", () => {
    const { icon, title } = markerBoxes(plan({ tone: "primary" }), () => 40);
    expect(icon).toEqual({ left: -14, right: 14, top: -28, bottom: 0 });
    expect(title).toEqual({ left: -20, right: 20, top: 2, bottom: 17 });
  });

  it("작은 아이콘은 보이는 크기보다 넓게 누를 수 있고, 좌표가 아이콘 가운데에 온다", () => {
    expect(boxOf({ tone: "symbol", titleSide: "right" })).toEqual([32, 16, 16]);
    const { icon } = markerBoxes(plan({ tone: "symbol" }), () => 0);
    expect([icon.right - icon.left, icon.left + icon.right]).toEqual([15, 0]);
  });

  it("이름표 자리는 최대 폭을 넘지 않는다", () => {
    const box = (m: Partial<MapMarker>) => markerBoxes(plan(m), () => 500).title!;
    const symbol = box({ tone: "symbol", titleSide: "left" });
    expect(symbol.right).toBeLessThan(0);
    expect(symbol.right - symbol.left).toBe(92);
    const strong = box({ tone: "symbol", titleSide: "left", titleStyle: "strong" });
    expect([strong.right - strong.left, strong.bottom - strong.top]).toEqual([107, 16]); // 최대 폭 104 + 좌우 외곽선 1.5씩
    const pin = box({ tone: "primary" });
    expect(pin.right - pin.left).toBe(96);
  });
});

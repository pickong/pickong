import { Coffee } from "lucide-react";
import { describe, expect, it } from "vitest";
import type { MapMarker } from "../types";
import { planMarkers } from "./markerDiff";
import { estimateMarkerSize, markerAnchorY, markerBoxes } from "./markerSize";

const base: MapMarker = { id: "a", position: { lat: 37.5, lng: 127 }, title: "이름", appearance: { colorToken: "--color-pin-brown", icon: Coffee } };
const plan = (m: Partial<MapMarker>, selected = false) => planMarkers([{ ...base, ...m }], selected ? "a" : null)[0];
const sizeOf = (m: Partial<MapMarker>, selected = false) => {
  const p = plan(m, selected);
  const size = estimateMarkerSize(p);
  return [size.w, size.h, markerAnchorY(p, size.h)];
};

describe("markerSize", () => {
  // 일정 · 컬렉션 · 프로필 등 다른 화면이 쓰는 모습입니다. 값이 바뀌면 그 화면의 지도도 바뀝니다.
  it("기존 마커의 크기와 기준점", () => {
    expect(sizeOf({ tone: "place" })).toEqual([24, 24, 12]);
    expect(sizeOf({ tone: "place" }, true)).toEqual([96, 48, 16]);
    expect(sizeOf({ tone: "place", alwaysShowTitle: true })).toEqual([96, 40, 12]);
    expect(sizeOf({ tone: "poi" })).toEqual([28, 20, 10]);
    expect(sizeOf({ tone: "cluster", label: "12" })).toEqual([32, 32, 16]);
    expect(sizeOf({ tone: "primary" })).toEqual([96, 44, 44]);
    expect(sizeOf({ tone: "primary", title: undefined }, true)).toEqual([36, 36, 36]);
  });

  it("작은 아이콘은 보이는 크기보다 넓게 누를 수 있고, 좌표가 아이콘 가운데에 온다", () => {
    expect(sizeOf({ tone: "symbol", titleSide: "right" })).toEqual([32, 32, 16]);
    const { icon } = markerBoxes(plan({ tone: "symbol" }), () => 0);
    expect([icon.right - icon.left, icon.left + icon.right]).toEqual([15, 0]);
  });

  it("이름이 짧은 핀은 왼쪽으로 치우쳐 그려지는 자리를 그대로 알려 준다", () => {
    const { icon, title } = markerBoxes(plan({ tone: "primary" }), () => 40);
    expect([title!.left, title!.right]).toEqual([-48, -8]);
    expect([icon.left, icon.right]).toEqual([-42, -14]);
  });

  it("이름표 자리는 최대 폭을 넘지 않는다", () => {
    const box = (m: Partial<MapMarker>) => markerBoxes(plan(m), () => 500).title!;
    const symbol = box({ tone: "symbol", titleSide: "left" });
    expect(symbol.right).toBeLessThan(0);
    expect(symbol.right - symbol.left).toBe(92);
    const pin = box({ tone: "primary" });
    expect(pin.right - pin.left).toBe(96);
  });
});

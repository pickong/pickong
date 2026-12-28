import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { expect, it, vi } from "vitest";
import type { LatLngBounds } from "@/shared/lib/geo";
import { usePlacesInBounds, useSystemPlaces } from "./queries";

/** 새 범위를 기다리는 동안의 TanStack Query 결과 */
const waiting = vi.hoisted(() => ({ data: { representative: true, cells: [[]], places: [{ id: "p" }], clusters: [] }, isPlaceholderData: true }));
vi.mock("@tanstack/react-query", async (load) => ({ ...(await load<object>()), useQuery: () => waiting }));

const neighborhood: LatLngBounds = { south: 37.5, west: 127.0, north: 37.51, east: 127.01 };
const tooWide: LatLngBounds = { south: 37.0, west: 126.5, north: 38.0, east: 127.5 };

function run<T>(hook: () => T): T {
  let out!: T;
  function Probe() {
    out = hook();
    return null;
  }
  renderToStaticMarkup(createElement(Probe));
  return out;
}

it.each([
  ["내 지도의 SYSTEM 장소", (b: LatLngBounds | null) => useSystemPlaces(b, "ALL", 13), { representative: false, cells: [] }],
  ["장소 직접 추가 지도", (b: LatLngBounds | null) => usePlacesInBounds(b), { places: [], clusters: [] }],
])("%s: 너무 넓거나 끈 범위에서는 이전 결과를 비우고, 기다리는 중으로 보지 않는다", (_, hook, empty) => {
  expect(run(() => hook(neighborhood))).toEqual(waiting);
  for (const bounds of [tooWide, null]) {
    expect(run(() => hook(bounds))).toEqual({ data: empty, isPlaceholderData: false });
  }
});

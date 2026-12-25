import type { MapMarker, MarkerTitleSide } from "../types";
import type { MarkerPlan } from "./markerDiff";

/** place 마커 원의 지름 (선택하면 크게, 색은 그대로) */
const PLACE_DIAMETER = 24;
const PLACE_SELECTED_DIAMETER = 32;
/** 일반 핀(primary · muted · fixed)의 지름 */
const PIN_DIAMETER = 28;
const PIN_SELECTED_DIAMETER = 36;
/** 핀 · 원 아래 이름표의 최대 폭과 차지하는 높이 */
export const TITLE_MAX_WIDTH = 96;
const TITLE_HEIGHT = 16;

/** symbol 마커: 보이는 아이콘 크기, 누를 수 있는 영역, 이름표 글자 · 최대 폭 · 높이, 아이콘과 이름표 사이 */
export const SYMBOL_ICON_SIZE = 15;
export const SYMBOL_TOUCH_SIZE = 32;
export const SYMBOL_FONT_SIZE = 11;
export const SYMBOL_TITLE_MAX_WIDTH = 92;
export const SYMBOL_TITLE_HEIGHT = 14;
export const SYMBOL_TITLE_GAP = 2;

export const placeDiameter = (selected: boolean) => (selected ? PLACE_SELECTED_DIAMETER : PLACE_DIAMETER);
export const pinDiameter = (selected: boolean) => (selected ? PIN_SELECTED_DIAMETER : PIN_DIAMETER);

/** 묶음 원의 지름: 글자가 길수록 크게 */
export const clusterDiameter = (m: MapMarker): number => 24 + Math.min(m.label?.length ?? 0, 4) * 4;

/** 마커 기준점의 세로 위치: 점 · 원은 원의 가운데, 핀은 아래 끝 */
export function markerAnchorY({ marker: m, selected }: MarkerPlan, height: number): number {
  if (m.tone === "place") return placeDiameter(selected) / 2;
  return m.tone === "poi" || m.tone === "cluster" || m.tone === "symbol" ? height / 2 : height;
}

export function estimateMarkerSize({ marker: m, selected, showTitle }: MarkerPlan): { w: number; h: number } {
  // 이름표는 아이콘 옆에 띄우므로 기준 크기에 넣지 않습니다.
  if (m.tone === "symbol") return { w: SYMBOL_TOUCH_SIZE, h: SYMBOL_TOUCH_SIZE };
  if (m.tone === "place") {
    const d = placeDiameter(selected);
    return { w: showTitle ? TITLE_MAX_WIDTH : d, h: d + (showTitle ? TITLE_HEIGHT : 0) };
  }
  if (m.tone === "poi") {
    return { w: 28, h: showTitle ? 36 : 20 };
  }
  if (m.tone === "cluster") {
    const d = clusterDiameter(m);
    return { w: d, h: d };
  }
  const pin = pinDiameter(selected);
  return { w: Math.max(pin, showTitle ? TITLE_MAX_WIDTH : pin), h: pin + (showTitle ? TITLE_HEIGHT : 0) };
}

/** 화면 위 사각형(px). 마커의 좌표가 가리키는 점을 (0, 0)으로 봅니다. */
export interface PixelBox {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

/** 이름표 글자의 폭(px). symbol은 원 없는 작은 아이콘의 이름표, title은 핀 · 원 아래 이름표 */
export type LabelWidth = (text: string, kind: "symbol" | "title") => number;

const centered = (w: number, h: number): PixelBox => ({ left: -w / 2, top: -h / 2, right: w / 2, bottom: h / 2 });

/** symbol 마커의 보이는 아이콘 */
export const SYMBOL_ICON_BOX = centered(SYMBOL_ICON_SIZE, SYMBOL_ICON_SIZE);

/** symbol 마커의 이름표. width는 글자 폭 */
export function symbolTitleBox(width: number, side: MarkerTitleSide): PixelBox {
  const w = Math.min(width, SYMBOL_TITLE_MAX_WIDTH);
  const edge = SYMBOL_ICON_SIZE / 2 + SYMBOL_TITLE_GAP;
  const half = SYMBOL_TITLE_HEIGHT / 2;
  switch (side) {
    case "right":
      return { left: edge, right: edge + w, top: -half, bottom: half };
    case "left":
      return { left: -edge - w, right: -edge, top: -half, bottom: half };
    case "top":
      return { left: -w / 2, right: w / 2, top: -edge - SYMBOL_TITLE_HEIGHT, bottom: -edge };
    case "bottom":
      return { left: -w / 2, right: w / 2, top: edge, bottom: edge + SYMBOL_TITLE_HEIGHT };
  }
}

/**
 * 마커가 화면에서 실제로 차지하는 자리: 아이콘(원 · 핀)과 이름표. 이름표가 없으면 title은 null.
 * 이름표가 있는 핀 · 원은 폭을 TITLE_MAX_WIDTH로 알려 주지만 내용은 이름 폭만큼만 차지해, 이름이 짧으면 왼쪽으로 치우쳐 그려집니다.
 * 여기서는 그려지는 그대로 계산합니다. 치우침을 고치면 center를 0으로 바꿉니다.
 */
export function markerBoxes(plan: MarkerPlan, labelWidth: LabelWidth): { icon: PixelBox; title: PixelBox | null } {
  const { marker: m, selected, showTitle } = plan;
  if (m.tone === "symbol") {
    return { icon: SYMBOL_ICON_BOX, title: showTitle ? symbolTitleBox(labelWidth(m.title!, "symbol"), m.titleSide!) : null };
  }
  const size = estimateMarkerSize(plan);
  const top = -markerAnchorY(plan, size.h);
  const d = m.tone === "place" ? placeDiameter(selected) : m.tone === "cluster" ? clusterDiameter(m) : m.tone === "poi" ? (selected ? 16 : 12) : pinDiameter(selected);
  if (!showTitle) return { icon: { left: -d / 2, right: d / 2, top, bottom: top + d }, title: null };
  const w = Math.min(labelWidth(m.title!, "title"), TITLE_MAX_WIDTH);
  const center = (Math.max(w, d) - size.w) / 2;
  const titleTop = top + d + 2;
  return {
    icon: { left: center - d / 2, right: center + d / 2, top, bottom: top + d },
    title: { left: center - w / 2, right: center + w / 2, top: titleTop, bottom: titleTop + 15 },
  };
}

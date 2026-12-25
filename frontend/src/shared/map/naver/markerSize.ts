import type { MapMarker, MarkerTitleSide } from "../types";
import type { MarkerPlan } from "./markerDiff";

/** place 마커 원의 지름 (선택하면 크게, 색은 그대로) */
const PLACE_DIAMETER = 24;
const PLACE_SELECTED_DIAMETER = 32;
/** 일반 핀(primary · muted · fixed)의 지름 */
const PIN_DIAMETER = 28;
const PIN_SELECTED_DIAMETER = 36;
/** 핀 · 원 아래 이름표의 최대 폭, 높이, 아이콘과의 사이 */
export const TITLE_MAX_WIDTH = 96;
const TITLE_HEIGHT = 15;
export const TITLE_GAP = 2;
/** 일반 장소 점(poi)의 지름 */
const POI_DIAMETER = 12;
const POI_SELECTED_DIAMETER = 16;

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

/** 마커의 좌표가 가리키는 아이콘(핀 · 원 · 점 · 누르는 영역)의 지름. 이름표는 넣지 않습니다 */
export function iconDiameter({ marker: m, selected }: MarkerPlan): number {
  if (m.tone === "symbol") return SYMBOL_TOUCH_SIZE;
  if (m.tone === "place") return placeDiameter(selected);
  if (m.tone === "poi") return selected ? POI_SELECTED_DIAMETER : POI_DIAMETER;
  if (m.tone === "cluster") return clusterDiameter(m);
  return pinDiameter(selected);
}

/**
 * 지도에 알려 줄 마커의 크기와 기준점. 아이콘만으로 정해 이름표가 있든 없든, 이름이 길든 짧든 같은 자리에 그립니다.
 * 기준점은 점 · 원은 가운데, 핀은 아래 끝입니다. 이름표는 이 크기 밖으로 넘치게 그립니다(createMarkerElement).
 */
export function markerIconBox(plan: MarkerPlan): { size: number; anchorX: number; anchorY: number } {
  const size = iconDiameter(plan);
  const tone = plan.marker.tone;
  const centered = tone === "place" || tone === "poi" || tone === "cluster" || tone === "symbol";
  return { size, anchorX: size / 2, anchorY: centered ? size / 2 : size };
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

/** 마커가 화면에서 차지하는 자리: 아이콘(원 · 핀)과 이름표. 이름표가 없으면 title은 null */
export function markerBoxes(plan: MarkerPlan, labelWidth: LabelWidth): { icon: PixelBox; title: PixelBox | null } {
  const { marker: m, showTitle } = plan;
  if (m.tone === "symbol") {
    return { icon: SYMBOL_ICON_BOX, title: showTitle ? symbolTitleBox(labelWidth(m.title!, "symbol"), m.titleSide!) : null };
  }
  const { size, anchorX, anchorY } = markerIconBox(plan);
  const icon = { left: -anchorX, right: size - anchorX, top: -anchorY, bottom: size - anchorY };
  if (!showTitle) return { icon, title: null };
  const w = Math.min(labelWidth(m.title!, "title"), TITLE_MAX_WIDTH);
  const top = icon.bottom + TITLE_GAP;
  return { icon, title: { left: -w / 2, right: w / 2, top, bottom: top + TITLE_HEIGHT } };
}

import { categoryPin, type MapPlace, type PlaceCandidate, type SystemPinColors } from "@/entities/place";
import type { LatLng, LatLngBounds } from "@/shared/lib/geo";
import { mapGridZoom, markerBoxes, planMarkers, SYMBOL_TOUCH_SIZE, type LabelWidth, type MapMarker, type MarkerAppearance, type MarkerTitleSide, type SymbolTitleStyle } from "@/shared/map";
import { toBuildingMarker } from "./buildingMarker";
import type { ComplexBuilding } from "./complexBuildings";
import { mapControlBoxes } from "./mapControls";
import { POI } from "./mapSelection";
import { poiSpacing } from "./poiDensity";
import { poiTitle, type PoiDesign } from "./poiDesign";
import { layoutPois, moveBox, pixelView, type BoxIndex, type PlacedPoi, type PoiItem, type PoiSlot } from "./poiLayout";
import { orderCandidates } from "./representatives";
import { mapGridCellSize, mercatorLatitude } from "./savedPinClusters";

/** 작은 아이콘으로 그릴 SYSTEM 장소 또는 복합 건물. id는 지도 마커 id */
export interface SystemPoi extends PoiItem {
  /** 그 장소. 복합 건물이면 이름을 대표로 보여 주는 장소 */
  place: MapPlace;
}

export type PlacedSystemPoi = PlacedPoi<SystemPoi>;

const toPoi = (place: MapPlace): SystemPoi => ({ id: POI + place.id, position: place.location, title: place.name, place });

/** 건물 이름표에서 장소 이름의 최대 글자 수. "+12"까지 이름표 폭(SYMBOL_TITLE_MAX_WIDTH)에 들어가게 합니다 */
const BUILDING_NAME_LENGTH = 6;

/** 복합 건물은 안의 장소 한 곳을 이름으로 씁니다("그래커피 +2"). 보이던 장소가 있으면 그 이름이라 확대해도 이름이 이어집니다. */
function buildingPoi(building: ComplexBuilding, shown: ReadonlySet<string>): SystemPoi {
  const { id, position } = toBuildingMarker(building);
  const place = building.places.find((p) => shown.has(p.id)) ?? building.places[0];
  const name = place.name.length > BUILDING_NAME_LENGTH ? `${place.name.slice(0, BUILDING_NAME_LENGTH).trimEnd()}…` : place.name;
  return { id, position, title: `${name} +${building.places.length - 1}`, place };
}

/** 카테고리 핀 색 토큰과 짝인 차분한 색 (globals.css --color-poi-*). 회원이 고른 핀 색도 같은 계열로 따라갑니다 */
export const poiColorToken = (pinToken: string) => pinToken.replace("--color-pin-", "--color-poi-");

const appearanceOf = (poi: SystemPoi, colors: SystemPinColors, dark: boolean): MarkerAppearance => {
  const { colorToken, icon } = categoryPin(poi.place.category, colors);
  return { colorToken: poiColorToken(colorToken), icon, ...(dark && { titleColorToken: colorToken.replace("--color-pin-", "--color-poi-title-") }) };
};

export const toPoiMarker = ({ item, side }: PlacedSystemPoi, colors: SystemPinColors, title: ReturnType<typeof poiTitle>): MapMarker => ({
  id: item.id,
  position: item.position,
  title: item.title,
  tone: "symbol",
  titleSide: side ?? undefined,
  titleStyle: title.style,
  appearance: appearanceOf(item, colors, title.dark),
});

/** 자리를 놓는 순서. 격자 칸 번호를 섞은 값이라 화면 한쪽부터 채워지지 않고, 지도를 옮겨도 같습니다. */
function cellOrder(p: LatLng, gridZoom: number): number {
  const cell = mapGridCellSize(gridZoom);
  let h = Math.imul(Math.floor(p.lng / cell), 0x9e3779b1) ^ Math.imul(Math.floor(mercatorLatitude(p.lat) / cell), 0x85ebca6b);
  h = Math.imul(h ^ (h >>> 15), 0x2c1b3c6d);
  return ((h ^ (h >>> 13)) >>> 0) / 2 ** 32;
}

/** 줌 12~16: 칸마다 한 자리. 같은 칸의 다른 후보는 겹칠 때 대신 그립니다 */
export function representativeSlots(
  cells: readonly (readonly PlaceCandidate[])[],
  gridZoom: number,
  options: Parameters<typeof orderCandidates>[1],
): PoiSlot<SystemPoi>[] {
  return cells.flatMap((cell) => {
    const places = orderCandidates(cell, options);
    return places.length ? [{ order: cellOrder(cell[0].place.location, gridZoom), candidates: places.map(toPoi) }] : [];
  });
}

/** 줌 17 이상: 장소 · 건물마다 한 자리. 칸마다 한 곳씩 돌아가며 놓아 한 골목이 자리를 다 차지하지 않게 합니다 */
export function individualSlots(places: readonly MapPlace[], buildings: readonly ComplexBuilding[], gridZoom: number, shown: ReadonlySet<string>): PoiSlot<SystemPoi>[] {
  const rounds = new Map<number, number>();
  return [...buildings.map((b) => buildingPoi(b, shown)), ...places.map(toPoi)].map((poi) => {
    const cell = cellOrder(poi.position, gridZoom);
    const round = rounds.get(cell) ?? 0;
    rounds.set(cell, round + 1);
    return { order: round + cell, candidates: [poi] };
  });
}

/**
 * 바로 앞 화면에서 그린 것과 이름표 자리. 먼저 자리를 주어 지도를 옮기거나 확대해도 남게 합니다.
 * 보이던 장소가 줌 17에서 복합 건물에 들어가면 그 건물을 보이던 것으로 봅니다.
 */
export function previousPlacement(
  shown: ReadonlySet<string>,
  placed: readonly PlacedSystemPoi[],
  buildings: readonly ComplexBuilding[],
): Map<string, MarkerTitleSide | null> {
  const previous = new Map<string, MarkerTitleSide | null>([...shown].map((id) => [POI + id, null]));
  for (const b of buildings) if (b.places.some((p) => shown.has(p.id))) previous.set(toBuildingMarker(b).id, null);
  for (const { item, side } of placed) previous.set(item.id, side);
  return previous;
}

export interface PoiLayerOptions {
  bounds: LatLngBounds;
  zoom: number;
  /** 저장 · 게시물 · 고른 장소 마커. SYSTEM 장소가 이 마커를 가리지 않게 비켜 갑니다 */
  fixed: readonly MapMarker[];
  selectedId: string | null;
  previous: ReadonlyMap<string, MarkerTitleSide | null>;
  labelWidth: LabelWidth;
  titleStyle?: SymbolTitleStyle;
  /** 개수를 줄이는 방식. 기본은 간격만 */
  density: { spacing: number; limit?: number };
  /** 내 위치 점. 늘 가장 위에 그리므로 SYSTEM 이름이 그 밑에 깔리지 않게 합니다 */
  userLocation?: LatLng | null;
  createIndex?: () => BoxIndex;
}

/** compact(B)는 누르는 영역이 겹치지 않을 만큼만, sparse(C) · balanced(D-1~3)는 줌별 간격 */
export const densityOf = (design: Exclude<PoiDesign, "current">, zoom: number) => ({
  spacing: design === "compact" ? SYMBOL_TOUCH_SIZE : poiSpacing(design === "sparse" ? "sparse" : "balanced", mapGridZoom(zoom)),
});

export function layoutPoiLayer(slots: readonly PoiSlot<SystemPoi>[], options: PoiLayerOptions): PlacedSystemPoi[] {
  const { bounds, zoom, fixed, selectedId, previous, labelWidth, titleStyle, density, userLocation, createIndex } = options;
  const view = pixelView(bounds, zoom);
  const obstacles = planMarkers(fixed, selectedId).flatMap((plan) => {
    const { x, y } = view.toPixel(plan.marker.position);
    const { icon, title } = markerBoxes(plan, labelWidth);
    return (title ? [icon, title] : [icon]).map((box) => moveBox(box, x, y));
  });
  if (userLocation) {
    const { x, y } = view.toPixel(userLocation);
    obstacles.push(moveBox({ left: -10, top: -10, right: 10, bottom: 10 }, x, y));
  }
  return layoutPois(slots, { view, bounds, obstacles, controls: mapControlBoxes(view), previous, labelWidth, titleStyle, createIndex, ...density });
}

/** 같은 장소를 같은 자리에 그렸는지 */
export const samePlacement = (a: readonly PlacedSystemPoi[], b: readonly PlacedSystemPoi[]) => {
  if (a.length !== b.length) return false;
  const sides = new Map(a.map((p) => [p.item.id, p.side]));
  return b.every((p) => sides.has(p.item.id) && sides.get(p.item.id) === p.side);
};

import { inBounds, type LatLng, type LatLngBounds } from "@/shared/lib/geo";
import { mapDegreesPerPixel, SYMBOL_ICON_BOX, symbolTitleBox, type LabelWidth, type MarkerTitleSide, type PixelBox, type SymbolTitleStyle } from "@/shared/map";
import { mercatorLatitude } from "./savedPinClusters";

/**
 * 작은 아이콘(symbol) 마커의 자리 정하기. 지도 SDK와 React를 쓰지 않는 순수 함수입니다.
 * 좌표를 화면 픽셀로 바꿔 아이콘과 이름표가 서로, 그리고 먼저 놓인 마커 · 버튼 · 화면 끝과 겹치지 않게 합니다.
 */

/** 화면에 보이는 지도와 그 크기(px) */
export interface PixelView {
  width: number;
  height: number;
  toPixel: (p: LatLng) => { x: number; y: number };
}

/** 북쪽이 위인 지도로 봅니다(회전 · 기울이기는 다루지 않음). */
export function pixelView(bounds: LatLngBounds, zoom: number): PixelView {
  const d = mapDegreesPerPixel(zoom);
  const north = mercatorLatitude(bounds.north);
  return {
    width: (bounds.east - bounds.west) / d,
    height: (north - mercatorLatitude(bounds.south)) / d,
    toPixel: ({ lat, lng }) => ({ x: (lng - bounds.west) / d, y: (north - mercatorLatitude(lat)) / d }),
  };
}

export const moveBox = (b: PixelBox, x: number, y: number): PixelBox => ({ left: b.left + x, right: b.right + x, top: b.top + y, bottom: b.bottom + y });
const grow = (b: PixelBox, by: number): PixelBox => ({ left: b.left - by, right: b.right + by, top: b.top - by, bottom: b.bottom + by });
export const boxesOverlap = (a: PixelBox, b: PixelBox) => a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;

/** 자리를 차지한 사각형 모음. 구현을 바꿔 속도를 비교할 수 있게 나눠 둡니다(mapEval.test.ts). */
export interface BoxIndex {
  add(box: PixelBox): void;
  hits(box: PixelBox): boolean;
}

/** 모두 하나씩 비교합니다. 한 화면의 마커 수에서는 화면을 칸으로 나눠 찾는 방식과 차이가 없어 단순한 쪽을 씁니다. */
export function boxList(): BoxIndex {
  const boxes: PixelBox[] = [];
  return { add: (box) => void boxes.push(box), hits: (box) => boxes.some((b) => boxesOverlap(b, box)) };
}

/** 아이콘 · 이름표가 다른 것과 떨어져야 하는 거리(px) */
const OBSTACLE_GAP = 3;
const TITLE_GAP = 2;
/** 화면 끝에서 이만큼 안쪽까지를 이름표 자리로 씁니다 */
const EDGE_GAP = 2;
/** 이름표를 시도하는 순서. 아이콘에 바로 붙는 네 자리뿐이라 이름이 장소에서 멀어지지 않습니다 */
const SIDES: readonly MarkerTitleSide[] = ["right", "left", "top", "bottom"];

export interface PoiItem {
  id: string;
  position: LatLng;
  title: string;
}

/** 한 자리에 그릴 후보들. 앞선 후보를 놓을 곳이 없으면 다음 후보를 봅니다 */
export interface PoiSlot<T extends PoiItem> {
  /** 놓는 순서. 작을수록 먼저이고, 화면 위치와 관계없이 정해져 지도를 옮겨도 같습니다 */
  order: number;
  candidates: readonly T[];
}

export interface PlacedPoi<T extends PoiItem> {
  item: T;
  /** null이면 아이콘만 */
  side: MarkerTitleSide | null;
}

export interface PoiLayoutOptions {
  view: PixelView;
  bounds: LatLngBounds;
  /** 먼저 자리를 잡은 저장 · 게시물 · 고른 장소 마커 (아이콘과 이름표) */
  obstacles: readonly PixelBox[];
  /** 지도 위 버튼 */
  controls: readonly PixelBox[];
  /** 바로 앞 화면에서 그린 장소와 이름표 자리 */
  previous: ReadonlyMap<string, MarkerTitleSide | null>;
  /** 아이콘끼리 가로 또는 세로로 이만큼 떨어뜨립니다(px). 누르는 영역이 겹치지 않도록 SYMBOL_TOUCH_SIZE 이상 */
  spacing: number;
  /** 화면 안에 그릴 최대 개수. 없으면 제한 없음 */
  limit?: number;
  labelWidth: LabelWidth;
  /** 이름표의 글자 모양. 크기가 달라 차지하는 자리도 다릅니다. 기본은 regular */
  titleStyle?: SymbolTitleStyle;
  createIndex?: () => BoxIndex;
}

/**
 * 1. 아이콘: 첫 후보가 보이던 곳이면 먼저, 그다음 order 순서로 놓습니다. 겹치면 같은 자리의 다음 후보, 모두 겹치면 그리지 않습니다.
 * 2. 이름표: 보이던 자리 먼저, 그다음 오른쪽 · 왼쪽 · 위 · 아래. 모두 겹치거나 화면 끝에 걸리면 아이콘만 둡니다.
 * 결과를 previous로 넣어 다시 계산하면 같은 결과가 나옵니다(화면이 결과를 기억했다가 다시 계산하므로 필요한 성질).
 */
export function layoutPois<T extends PoiItem>(slots: readonly PoiSlot<T>[], options: PoiLayoutOptions): PlacedPoi<T>[] {
  const { view, bounds, previous, spacing, limit = Infinity, labelWidth, titleStyle = "regular", createIndex = boxList } = options;
  const ordered = [...slots].sort((a, b) => a.order - b.order);

  const fixed = createIndex();
  for (const box of [...options.obstacles, ...options.controls]) fixed.add(box);
  /** 아이콘마다 spacing 크기의 영역. 두 영역이 겹치면 너무 가깝습니다 */
  const territories = createIndex();
  const icons = createIndex();
  const half = spacing / 2;

  const placed: { item: T; x: number; y: number }[] = [];
  let onScreen = 0;
  const tryIcon = (item: T) => {
    const visible = inBounds(item.position, bounds);
    if (visible && onScreen >= limit) return false;
    const { x, y } = view.toPixel(item.position);
    const territory = { left: x - half, right: x + half, top: y - half, bottom: y + half };
    const icon = moveBox(SYMBOL_ICON_BOX, x, y);
    if (territories.hits(territory) || fixed.hits(grow(icon, OBSTACLE_GAP))) return false;
    territories.add(territory);
    icons.add(icon);
    placed.push({ item, x, y });
    if (visible) onScreen++;
    return true;
  };
  const isKept = ({ candidates: [first] }: PoiSlot<T>) => !!first && previous.has(first.id);
  const rest = ordered.filter((slot) => !(isKept(slot) && tryIcon(slot.candidates[0])));
  for (const slot of rest) slot.candidates.some(tryIcon);

  const titles = createIndex();
  const sides = new Map<string, MarkerTitleSide>();
  const tryTitle = ({ item, x, y }: (typeof placed)[number], side: MarkerTitleSide) => {
    const box = moveBox(symbolTitleBox(labelWidth(item.title, titleStyle), side, titleStyle), x, y);
    // 자기 아이콘과는 닿지 않으므로(SYMBOL_TITLE_GAP) 모든 아이콘과 비교합니다. 여백은 다른 이름표 · 고정 마커에만 둡니다.
    if (crossesEdge(box, view) || icons.hits(box) || fixed.hits(box) || titles.hits(grow(box, TITLE_GAP))) return false;
    titles.add(box);
    sides.set(item.id, side);
    return true;
  };
  const waiting = placed.filter((p) => {
    const side = previous.get(p.item.id);
    return !side || !tryTitle(p, side);
  });
  for (const p of waiting) SIDES.some((side) => tryTitle(p, side));

  return placed.map(({ item }) => ({ item, side: sides.get(item.id) ?? null }));
}

/** 화면 끝에 걸려 일부만 보이는지. 화면 밖에 온전히 있는 이름표는 지도를 끌 때 보이므로 그대로 둡니다. */
export function crossesEdge(box: PixelBox, { width, height }: { width: number; height: number }, gap = EDGE_GAP): boolean {
  const inside = box.left >= gap && box.top >= gap && box.right <= width - gap && box.bottom <= height - gap;
  const outside = box.right <= 0 || box.bottom <= 0 || box.left >= width || box.top >= height;
  return !inside && !outside;
}

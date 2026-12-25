import type { MapPlace, PlaceCandidate } from "@/entities/place";
import { inBounds, type LatLngBounds } from "@/shared/lib/geo";

export interface RepresentativeOptions {
  /** 화면에 보이는 범위 */
  bounds: LatLngBounds;
  /** 지금 SYSTEM 장소로 그려도 되는지 (저장 · 게시물 핀으로 그리는 장소, 카테고리가 다른 장소는 false) */
  usable: (place: MapPlace) => boolean;
  /** 바로 앞 화면에서 그리던 장소 id. 저장 · 게시물 핀으로 그리던 장소도 넣어, 저장을 취소하면 그 장소가 대표로 돌아오게 합니다 */
  shown: ReadonlySet<string>;
}

/**
 * 한 칸의 후보를 그릴 순서로 늘어놓습니다.
 * 1. 화면 안에 있는 쓸 수 있는 후보 중, 가장 높은 등급이면서 이미 보이던 곳.
 *    지도를 조금 옮길 때 가게가 바뀌지 않게 하되, 더 중요한 등급의 장소가 들어오면 그쪽으로 바꿉니다.
 * 2. 화면 안의 나머지 후보 (받은 순서)
 * 3. 화면 밖 후보 (화면 바로 밖. 지도를 끌 때 바로 보이게)
 */
export function orderCandidates(
  cell: readonly PlaceCandidate[],
  { bounds, usable, shown }: RepresentativeOptions,
): MapPlace[] {
  const candidates = cell.filter((c) => usable(c.place));
  const visible = candidates.filter((c) => inBounds(c.place.location, bounds));
  const kept = visible.find((c) => c.tier === visible[0].tier && shown.has(c.place.id));
  return [...new Set([...(kept ? [kept] : []), ...visible, ...candidates])].map((c) => c.place);
}

/**
 * 격자 칸마다 그릴 장소를 한 곳 고릅니다(orderCandidates의 첫 번째).
 * 칸마다 몇 곳을 그릴지만 정합니다. 화면 전체의 마커 수 제한과 겹침 처리는 칸 크기와 따로 다룰 정책이라 여기에 없습니다(poiLayout.ts).
 */
export const pickRepresentatives = (cells: readonly (readonly PlaceCandidate[])[], options: RepresentativeOptions): MapPlace[] =>
  cells.flatMap((cell) => orderCandidates(cell, options).slice(0, 1));

export const sameIds = (a: ReadonlySet<string>, b: ReadonlySet<string>) =>
  a.size === b.size && [...a].every((id) => b.has(id));

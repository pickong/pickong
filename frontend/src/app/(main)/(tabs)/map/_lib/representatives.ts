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
 * 격자 칸마다 그릴 장소를 한 곳 고릅니다.
 * 1. 화면 안에 있는 쓸 수 있는 후보 중, 가장 높은 등급이면서 이미 보이던 곳이 있으면 그대로 둡니다.
 *    지도를 조금 옮길 때 가게가 바뀌지 않게 하되, 더 중요한 등급의 장소가 들어오면 그쪽으로 바꿉니다.
 * 2. 없으면 화면 안에서 순서가 가장 앞선 후보
 * 3. 화면 안에 후보가 없으면 순서가 가장 앞선 후보 (화면 바로 밖. 지도를 끌 때 바로 보이게)
 * 칸마다 몇 곳을 그릴지만 정합니다. 화면 전체의 마커 수 제한은 칸 크기와 따로 다룰 정책이라 여기에 없습니다.
 */
export function pickRepresentatives(
  cells: readonly (readonly PlaceCandidate[])[],
  { bounds, usable, shown }: RepresentativeOptions,
): MapPlace[] {
  return cells.flatMap((cell) => {
    const candidates = cell.filter((c) => usable(c.place));
    const visible = candidates.filter((c) => inBounds(c.place.location, bounds));
    const kept = visible.find((c) => c.tier === visible[0].tier && shown.has(c.place.id));
    const picked = kept ?? visible[0] ?? candidates[0];
    return picked ? [picked.place] : [];
  });
}

export const sameIds = (a: ReadonlySet<string>, b: ReadonlySet<string>) =>
  a.size === b.size && [...a].every((id) => b.has(id));

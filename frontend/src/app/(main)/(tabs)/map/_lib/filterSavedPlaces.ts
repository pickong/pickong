import type { PlaceCategory, SavedPlace, VisitStatus } from "@/entities/place";

export interface SavedPlaceFilter {
  query: string;
  collectionId: string | "ALL" | "NONE";
  category: PlaceCategory | "ALL";
  visit: VisitStatus | "ALL";
}

export const EMPTY_FILTER: SavedPlaceFilter = { query: "", collectionId: "ALL", category: "ALL", visit: "ALL" };

/** 전체 · 컬렉션 없음이 아니라 컬렉션 하나를 골랐는지 */
export const isCollectionSelected = (collectionId: SavedPlaceFilter["collectionId"]) =>
  collectionId !== "ALL" && collectionId !== "NONE";

/**
 * 지도에 그릴 저장 장소: 필터를 거친 장소에, 검색에서 고른 장소가 저장한 곳이면 필터와 관계없이 더합니다.
 * 저장한 곳은 주변 장소로 그리지 않으므로, 더하지 않으면 컬렉션 · 카테고리로 걸러진 동안 검색에서 고른 곳이 지도에 보이지 않습니다.
 */
export function withPickedPlace(filtered: SavedPlace[], saved: readonly SavedPlace[], pickedPlaceId: string | null): SavedPlace[] {
  if (!pickedPlaceId || filtered.some((s) => s.place.id === pickedPlaceId)) return filtered;
  const picked = saved.find((s) => s.place.id === pickedPlaceId);
  return picked ? [...filtered, picked] : filtered;
}

/** 내 지도와 저장 목록이 같은 조건으로 걸러 보도록 공통 함수로 둡니다. */
export function filterSavedPlaces(saved: SavedPlace[], f: SavedPlaceFilter): SavedPlace[] {
  const q = f.query.replace(/\s+/g, "").toLowerCase();
  return saved.filter((s) => {
    if (q && !(s.place.name + s.place.region + s.place.address).replace(/\s+/g, "").toLowerCase().includes(q)) return false;
    if (f.collectionId === "NONE" && s.collectionIds.length > 0) return false;
    if (isCollectionSelected(f.collectionId) && !s.collectionIds.includes(f.collectionId)) return false;
    if (f.category !== "ALL" && s.place.category !== f.category) return false;
    if (f.visit !== "ALL" && s.visitStatus !== f.visit) return false;
    return true;
  });
}

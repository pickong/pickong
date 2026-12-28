import { isPublicMapPlace, type MapPlace, type Place, type PlaceCategory } from "@/entities/place";

export interface NearbyOptions {
  /** 지도 표시 범위가 ‘내 장소만’(#300): 게시물 · SYSTEM 장소를 그리지 않습니다. 검색에서 고른 장소(focus)만 예외입니다. */
  mineOnly: boolean;
  /** 저장한 모든 장소 id. 저장 핀과 겹치지 않게 주변 장소에서 뺍니다. */
  savedPlaceIds: Set<string>;
  category: PlaceCategory | "ALL";
  /** 고른 주변 장소. 지도를 옮기거나 축소해도 점을 유지합니다. */
  picked: PickedPlace | null;
  /** 검색에서 고른 장소. 표시 범위 · 카테고리 · 줌과 관계없이 늘 보여 줍니다(찾아간 곳이 지도에 없으면 안 되므로) */
  focus: Place | null;
}

/** 고른 주변 장소와, 고를 때 SYSTEM 장소였는지 (축소해 SYSTEM 목록에서 빠져도 같은 모습으로 남깁니다) */
export interface PickedPlace {
  place: MapPlace;
  system: boolean;
}

/**
 * 고른 주변 장소를 계속 그릴지. 공개 지도 장소는 그 장소를 가져온 조회가 다시 불러오면 버립니다(새 목록에 있으면 거기서 그려짐).
 * 축소하거나 화면이 넓어 조회하지 않는 동안(isEnabled: false)에는 비교할 새 목록이 없으므로 그대로 둡니다.
 * @param version 고를 때 그 조회의 dataUpdatedAt
 */
export const keepsPicked = (place: MapPlace, version: number, query: { isEnabled: boolean; dataUpdatedAt: number }) =>
  !isPublicMapPlace(place) || !query.isEnabled || version === query.dataUpdatedAt;

/** 그릴 주변 장소와, 그중 카테고리 핀으로 그릴 SYSTEM 장소 id */
export interface NearbyToShow {
  places: MapPlace[];
  systemIds: ReadonlySet<string>;
}

/**
 * 출처가 SYSTEM인 장소를 그리기 시작하는 줌. 이보다 축소하면 화면이 15km를 넘어 조회하지 않는 범위입니다(모바일 기준).
 */
export const SYSTEM_PLACE_MIN_ZOOM = 12;

/** 이 줌에서 SYSTEM 장소를 그리는지 (어떤 모습이든) */
export const showsSystemPlaces = (zoom: number) => zoom >= SYSTEM_PLACE_MIN_ZOOM;

/**
 * 줌별 SYSTEM 장소 모습 (#255, 확대할수록 자세히). 줌은 소수점을 버리고 봅니다.
 * - hidden: 11 이하. 그리지 않음 (화면이 너무 넓어 조회하지 않음)
 * - representative: 12~16. 화면 격자 칸마다 실제 장소 한 곳(representatives.ts). 숫자 원 · 건물 개수 배지는 없습니다
 * - all: 17 이상. 모든 장소 낱개 핀 (복합 건물 포함). 골목 단위에서는 가게를 하나하나 봅니다
 * 카테고리로 거르는 것은 줌 규칙이 아니라 카테고리 칩에 맡깁니다.
 */
export type SystemPlaceView = "hidden" | "representative" | "all";

export const SYSTEM_ALL_ZOOM = 17;

export function systemPlaceView(zoom: number): SystemPlaceView {
  const level = Math.floor(zoom);
  if (level < SYSTEM_PLACE_MIN_ZOOM) return "hidden";
  if (level < SYSTEM_ALL_ZOOM) return "representative";
  return "all";
}

/**
 * 내 지도에 그릴 주변 장소. 저장 장소 핀은 따로 그립니다.
 * feedPlaces는 게시물 장소(#300), systemPlaces는 SYSTEM 장소입니다 (줌 12~16은 고른 대표, 17 이상은 전부, 표시 범위가 ALL이 아니면 빈 목록).
 * 같은 장소는 내 저장 → 게시물 → SYSTEM 순서로 한 번만 그립니다. 같은 장소인지는 id로만 봅니다(좌표 · 주소가 같아도 다른 장소).
 */
export function nearbyToShow(
  feedPlaces: readonly MapPlace[],
  systemPlaces: readonly MapPlace[],
  { mineOnly, savedPlaceIds, category, picked, focus }: NearbyOptions,
): NearbyToShow {
  const matches = (p: MapPlace) => !mineOnly && !savedPlaceIds.has(p.id) && (category === "ALL" || p.category === category);
  const fromFeed = feedPlaces.filter(matches);
  // 게시물에 올라간 SYSTEM 장소는 두 조회에 모두 나옵니다. 같은 장소(id)는 게시물 핀으로만 그립니다.
  // 둘 다 두면 주소 · 좌표가 같아 한 곳이 "2곳짜리 복합 건물"로 그려집니다.
  const feedIds = new Set(fromFeed.map((p) => p.id));
  const system = systemPlaces.filter((p) => matches(p) && !feedIds.has(p.id));
  const places = [...fromFeed, ...system];
  const systemIds = new Set(system.map((p) => p.id));
  const has = (p: MapPlace) => places.some((x) => x.id === p.id);
  if (picked && matches(picked.place) && !has(picked.place)) {
    places.push(picked.place);
    if (picked.system) systemIds.add(picked.place.id);
  }
  if (focus && !savedPlaceIds.has(focus.id) && !has(focus)) places.push(focus);
  return { places, systemIds };
}

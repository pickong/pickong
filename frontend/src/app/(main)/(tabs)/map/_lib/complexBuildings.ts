import { categoryLabel, type MapPlace } from "@/entities/place";
import { distanceMeters, type LatLng } from "@/shared/lib/geo";

/**
 * 같은 주소에서 이 거리 안에 있는 장소는 한 건물로 봅니다.
 * 같은 건물이 출입구 · 동마다 조금씩 다른 좌표로 찍힌 경우를 묶고(예: 서울숲에이원 7m),
 * 주소만 같고 멀리 떨어진 단지형 주소는 묶지 않도록 짧게 둡니다 (place_category_mapping.md 10.7).
 */
export const SAME_BUILDING_METERS = 10;

/**
 * 화면에 쓰는 이름. 장소 자체의 카테고리(place_categories)가 아니라 "한 건물에 여러 장소가 있다"는
 * 지도 화면만의 표시라 DB나 entities에 두지 않습니다.
 */
export const COMPLEX_BUILDING_LABEL = "복합 건물";

/** 한 건물(같은 주소, 서로 10m 이내)에 있는 여러 장소 */
export interface ComplexBuilding {
  /** 주소 + 가장 앞선 좌표로 만든 식별자. 같은 장소들이면 늘 같습니다. */
  id: string;
  address: string;
  /** 장소 좌표들의 중심 */
  location: LatLng;
  /** 2곳 이상. 받은 순서 그대로입니다. */
  places: MapPlace[];
}

const addressOf = (place: MapPlace) => place.address?.trim() ?? "";
const coordKey = ({ lat, lng }: LatLng) => `${lat},${lng}`;

/**
 * 주소가 같고 서로 10m 이내인 장소를 하나의 복합 건물로 묶습니다. 혼자 있는 장소는 singles에 그대로 둡니다.
 * <p>A–B, B–C가 각각 10m 이내면 A · B · C가 한 건물입니다. 주소가 없는 장소는 어느 건물인지 알 수 없어 묶지 않고,
 * 주소가 다르면 좌표가 같아도 묶지 않습니다.
 *
 * @param keepSingle 묶지 않고 그대로 둘 장소 id. 줌 12~16의 대표 장소처럼 칸마다 한 곳만 고른 장소는, 묶어서 세면
 *   배지 숫자가 건물 전체의 장소 수로 잘못 읽히므로 묶지 않습니다
 */
export function groupComplexBuildings(
  places: readonly MapPlace[],
  keepSingle?: ReadonlySet<string>,
): { singles: MapPlace[]; buildings: ComplexBuilding[] } {
  const byAddress = new Map<string, MapPlace[]>();
  const singles: MapPlace[] = [];
  for (const place of places) {
    const address = addressOf(place);
    if (!address || keepSingle?.has(place.id)) {
      singles.push(place);
      continue;
    }
    const list = byAddress.get(address);
    if (list) list.push(place);
    else byAddress.set(address, [place]);
  }

  const buildings: ComplexBuilding[] = [];
  for (const [address, list] of byAddress) {
    for (const group of linkWithin(list, SAME_BUILDING_METERS)) {
      if (group.length === 1) {
        singles.push(group[0]);
        continue;
      }
      buildings.push({ id: `${address}|${firstCoordKey(group)}`, address, location: centerOf(group), places: group });
    }
  }
  return { singles, buildings };
}

/** 서로 maxMeters 이내로 이어지는 장소끼리 묶습니다 (받은 순서 유지). 주소 하나의 장소 수는 적어 모든 쌍을 비교합니다. */
function linkWithin(list: MapPlace[], maxMeters: number): MapPlace[][] {
  const parent = list.map((_, i) => i);
  const root = (i: number): number => (parent[i] === i ? i : (parent[i] = root(parent[i])));
  for (let i = 0; i < list.length; i++) {
    for (let j = i + 1; j < list.length; j++) {
      if (distanceMeters(list[i].location, list[j].location) <= maxMeters) parent[root(j)] = root(i);
    }
  }
  const groups = new Map<number, MapPlace[]>();
  list.forEach((place, i) => {
    const r = root(i);
    const group = groups.get(r);
    if (group) group.push(place);
    else groups.set(r, [place]);
  });
  return [...groups.values()];
}

/** 겹치는 좌표는 한 번만 세어 중심을 구합니다 (한 좌표에 장소가 몰려도 중심이 그쪽으로 쏠리지 않게). */
function centerOf(group: MapPlace[]): LatLng {
  const unique = new Map(group.map((p) => [coordKey(p.location), p.location]));
  let lat = 0;
  let lng = 0;
  for (const point of unique.values()) {
    lat += point.lat;
    lng += point.lng;
  }
  return { lat: lat / unique.size, lng: lng / unique.size };
}

const firstCoordKey = (group: MapPlace[]) => group.map((p) => coordKey(p.location)).sort()[0];

/** 이 장소가 들어 있는 복합 건물 (없으면 null) */
export function buildingOf(buildings: readonly ComplexBuilding[], placeId: string): ComplexBuilding | null {
  return buildings.find((b) => b.places.some((p) => p.id === placeId)) ?? null;
}

/**
 * 복합 건물 시트의 검색. 이름이나 카테고리 이름에 검색어가 들어 있는 장소를 받은 순서대로 돌려줍니다.
 * 주소는 건물 안 장소가 모두 같아 보지 않습니다. 검색어가 비어 있으면 전체입니다.
 */
export function filterBuildingPlaces(places: readonly MapPlace[], query: string): MapPlace[] {
  const q = query.trim().toLowerCase();
  if (!q) return [...places];
  return places.filter((p) => p.name.toLowerCase().includes(q) || categoryLabel(p.category).toLowerCase().includes(q));
}

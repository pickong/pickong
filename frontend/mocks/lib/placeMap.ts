/**
 * 지도 범위의 장소를 묶는 규칙. 백엔드 PlaceQueryService · MapGridPolicy · PlaceMapQueryAdapter와 같게 맞춥니다.
 *
 * 1. 같은 좌표끼리 묶습니다. 좌표 수가 MAX_SPOTS 이하이면 그대로 돌려줍니다.
 * 2. 넘으면 화면을 격자(메르카토르 기준 정사각형)로 나눠 칸마다 묶습니다.
 * 3. 한 곳만 있는 묶음은 장소로, 여러 곳이면 묶음(개수 · 평균 위치 · 범위)으로 돌려줍니다.
 */

/** 화면에 그대로 표시할 최대 좌표 수. 넘으면 격자로 묶습니다. */
export const MAX_SPOTS = 200;

/** 묶지 않은 목록(cluster=false)의 최대 장소 수 */
export const MAX_LIST = 500;

/** 긴 변을 나누는 최대 칸 수. 2의 거듭제곱으로 올리므로 실제로는 이 값의 절반 ~ 이 값입니다. */
const MAX_CELLS_PER_SIDE = 10;
const MAX_LATITUDE = 85.05;

export interface Bounds {
  west: number;
  south: number;
  east: number;
  north: number;
}

export interface MapPoint {
  lat: number;
  lng: number;
}

export interface MapCluster {
  lat: number;
  lng: number;
  count: number;
  bounds: Bounds;
}

const mercatorLatitude = (latitude: number) => {
  const clamped = Math.min(Math.max(latitude, -MAX_LATITUDE), MAX_LATITUDE);
  return (Math.log(Math.tan(((45 + clamped / 2) * Math.PI) / 180)) * 180) / Math.PI;
};

/** 범위에 맞는 격자 한 칸의 크기(도). 2의 거듭제곱이라 같은 축척에서 지도를 옮겨도 묶음이 바뀌지 않습니다. */
export function cellSize({ west, south, east, north }: Bounds): number {
  const width = east - west;
  const height = mercatorLatitude(north) - mercatorLatitude(south);
  const cell = Math.max(Math.max(width, height) / MAX_CELLS_PER_SIDE, Number.MIN_VALUE);
  return 2 ** Math.ceil(Math.log2(cell));
}

/** 줌으로 칸 크기를 정할 때 받는 줌과, 그때 긴 변의 최대 칸 수 (백엔드 MapGridPolicy와 같음) */
export const MIN_ZOOM = 11;
export const MAX_ZOOM = 21;
const MAX_CELLS_PER_SIDE_AT_ZOOM = 64;

/** 묶는 칸의 크기. 줌을 받으면 줌으로 정하고, 범위가 그 줌의 화면보다 훨씬 넓거나 줌이 없으면 범위로 정합니다. */
export function gridCellSize(bounds: Bounds, zoom: number | null): number {
  if (zoom === null) return cellSize(bounds);
  const cell = 2 ** (6 - zoom);
  const longSide = Math.max(bounds.east - bounds.west, mercatorLatitude(bounds.north) - mercatorLatitude(bounds.south));
  return longSide <= cell * MAX_CELLS_PER_SIDE_AT_ZOOM ? cell : cellSize(bounds);
}

export const inBounds = (p: MapPoint, b: Bounds) =>
  p.lat >= b.south && p.lat <= b.north && p.lng >= b.west && p.lng <= b.east;

function groupBy<T extends MapPoint>(points: T[], key: (p: T) => string): T[][] {
  const groups = new Map<string, T[]>();
  for (const p of points) {
    const k = key(p);
    const group = groups.get(k);
    if (group) group.push(p);
    else groups.set(k, [p]);
  }
  return [...groups.values()];
}

function toCluster(group: MapPoint[]): MapCluster {
  let lat = 0;
  let lng = 0;
  const bounds = { west: Infinity, south: Infinity, east: -Infinity, north: -Infinity };
  for (const p of group) {
    lat += p.lat;
    lng += p.lng;
    bounds.west = Math.min(bounds.west, p.lng);
    bounds.south = Math.min(bounds.south, p.lat);
    bounds.east = Math.max(bounds.east, p.lng);
    bounds.north = Math.max(bounds.north, p.lat);
  }
  return { lat: lat / group.length, lng: lng / group.length, count: group.length, bounds };
}

/** 줌으로 정한 칸을 쓰면 범위에 걸친 칸을 범위 밖까지 전부 세고, 아니면 범위 안만 셉니다 (백엔드 MapCells와 같음). */
function gridPoints<T extends MapPoint>(all: T[], bounds: Bounds, zoom: number | null, cell: number): T[] {
  if (zoom === null || cell !== 2 ** (6 - zoom)) return all.filter((p) => inBounds(p, bounds));
  const x = (lng: number) => Math.floor(lng / cell);
  const y = (lat: number) => Math.floor(mercatorLatitude(lat) / cell);
  return all.filter((p) =>
    x(p.lng) >= x(bounds.west) && x(p.lng) <= x(bounds.east) && y(p.lat) >= y(bounds.south) && y(p.lat) <= y(bounds.north));
}

/** 장소(범위를 뺀 나머지 조건으로 거른 목록) 중 범위 안을 혼자 있는 장소와 묶음으로 나눕니다. */
export function clusterPlaces<T extends MapPoint>(all: T[], bounds: Bounds, zoom: number | null = null): { places: T[]; clusters: MapCluster[] } {
  let groups = groupBy(all.filter((p) => inBounds(p, bounds)), (p) => `${p.lng},${p.lat}`);
  if (groups.length > MAX_SPOTS) {
    const cell = gridCellSize(bounds, zoom);
    groups = groupBy(gridPoints(all, bounds, zoom, cell), (p) => `${Math.floor(p.lng / cell)},${Math.floor(mercatorLatitude(p.lat) / cell)}`);
  }
  const places: T[] = [];
  const clusters: MapCluster[] = [];
  for (const group of groups) {
    if (group.length === 1) places.push(group[0]);
    else clusters.push(toCluster(group));
  }
  return { places, clusters };
}

/** 지도 대표 장소의 칸당 후보 수와 기본 등급 (백엔드 RepresentativeRanking과 같음) */
const CANDIDATES_PER_CELL = 5;
const DEFAULT_TIER = 1;

/** 범위에 걸친 칸마다 id 순으로 후보를 고릅니다. 칸은 범위 밖 부분까지 봅니다. 장소가 없는 칸은 빠집니다. */
export function representativeCells<T extends MapPoint & { id: string }>(all: T[], bounds: Bounds, zoom: number): (T & { tier: number })[][] {
  const cell = gridCellSize(bounds, zoom);
  const x = (lng: number) => Math.floor(lng / cell);
  const y = (lat: number) => Math.floor(mercatorLatitude(lat) / cell);
  const touching = all.filter((p) =>
    x(p.lng) >= x(bounds.west) && x(p.lng) <= x(bounds.east) && y(p.lat) >= y(bounds.south) && y(p.lat) <= y(bounds.north));
  return groupBy(touching, (p) => `${x(p.lng)},${y(p.lat)}`).map((group) =>
    group
      .sort((a, b) => (a.id < b.id ? -1 : 1))
      .slice(0, CANDIDATES_PER_CELL)
      .map((p) => ({ ...p, tier: DEFAULT_TIER })));
}

/** 묶지 않은 목록. 백엔드처럼 이름순으로 MAX_LIST곳까지 */
export function listPlaces<T extends MapPoint & { id: string; name: string }>(points: T[]): T[] {
  return [...points]
    .sort((a, b) => a.name.localeCompare(b.name, "ko") || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
    .slice(0, MAX_LIST);
}

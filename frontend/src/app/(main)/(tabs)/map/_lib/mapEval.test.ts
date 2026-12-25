import { createHmac } from "node:crypto";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { gzipSync } from "node:zlib";
import { afterAll, beforeAll, describe, it, vi } from "vitest";
import { formatClusterCount, placeApi, quantizePlaceBounds, savedPlaceApi, type MapPlace, type PlaceCluster, type SavedPlace } from "@/entities/place";
import { postApi } from "@/entities/post";
import { inBounds, type LatLng, type LatLngBounds } from "@/shared/lib/geo";
import { mapGridZoom, type MapMarker } from "@/shared/map";
import { toClusterMarker } from "../../../_lib/clusterMarker";
import { toBuildingMarker } from "./buildingMarker";
import { groupComplexBuildings } from "./complexBuildings";
import { nearbyToShow, systemPlaceView } from "./nearbyToShow";
import { pickRepresentatives } from "./representatives";
import { layoutSavedPins, mapGridCellSize, mercatorLatitude, toSavedClusterMarker } from "./savedPinClusters";

/**
 * 지도 조회 · 묶음 측정 (오프라인 재현). 실제 백엔드에 화면이 보내는 것과 같은 요청을 보내고, 화면이 쓰는 함수로 마커를 계산합니다.
 * 줌 12~16을 예전 숫자 묶음(cluster)과 지금의 대표 장소(representative)로 각각 그려, 저장 · 게시물 마커까지 같은 조건에서 비교합니다.
 * 브라우저 · 네이버 지도는 쓰지 않으므로 좌표 → 화면 위치는 512px 타일 식으로 계산한 값입니다.
 * 평소에는 건너뛰고 MAP_EVAL_URL이 있을 때만 실행합니다. 실행 방법은 backend/scripts/map-eval/README.md
 */
const BASE_URL = process.env.MAP_EVAL_URL;
const SECRET = process.env.MAP_EVAL_JWT_SECRET ?? "";
const OUT_DIR = process.env.MAP_EVAL_OUT ?? "";
/** 표시율(장소가 있는 칸 중 마커가 보이는 칸)을 재려면 필요한 장소 목록. dump.sql의 결과 */
const DUMP = process.env.MAP_EVAL_DUMP;
const REPEATS = Number(process.env.MAP_EVAL_REPEATS ?? 20);

/** backend/scripts/map-eval/seed.sql의 회원 */
const SAVER = 900001;
const PLAIN = 900002;

const REGIONS: { name: string; center: LatLng }[] = [
  { name: "성수", center: { lng: 127.0525, lat: 37.5446 } },
  { name: "강남역", center: { lng: 127.0276, lat: 37.4979 } },
  { name: "홍대", center: { lng: 126.9236, lat: 37.5563 } },
  { name: "잠실", center: { lng: 127.1001, lat: 37.5133 } },
  { name: "명동", center: { lng: 126.985, lat: 37.5636 } },
  { name: "대전둔산", center: { lng: 127.3849, lat: 36.3515 } },
  { name: "대전신탄진", center: { lng: 127.4283, lat: 36.4503 } },
  { name: "대전외곽", center: { lng: 127.5, lat: 36.28 } },
];
/** 지도 크기: 최대 폭 480px, 높이는 화면 높이 - 250px (최소 360px) */
const SCREENS = [
  { width: 480, height: 594 },
  { width: 390, height: 594 },
  { width: 480, height: 830 },
  { width: 360, height: 390 },
];
const ZOOMS = [12, 13, 14, 15, 16, 17];

interface View {
  center: LatLng;
  zoom: number;
  width: number;
  height: number;
}

/** GL 지도: 512px 타일이라 줌 z에서 1px = 360 / 512 / 2^z 도 (메르카토르) */
const degreesPerPixel = (zoom: number) => 360 / 512 / 2 ** zoom;
const latitudeOf = (mercator: number) => (Math.atan(Math.exp((mercator * Math.PI) / 180)) * 360) / Math.PI - 90;

function boundsOf({ center, zoom, width, height }: View): LatLngBounds {
  const d = degreesPerPixel(zoom);
  const y = mercatorLatitude(center.lat);
  return {
    west: center.lng - (width / 2) * d,
    east: center.lng + (width / 2) * d,
    south: latitudeOf(y - (height / 2) * d),
    north: latitudeOf(y + (height / 2) * d),
  };
}

function toPixel(p: LatLng, { center, zoom, width, height }: View) {
  const d = degreesPerPixel(zoom);
  return {
    x: width / 2 + (p.lng - center.lng) / d,
    y: height / 2 - (mercatorLatitude(p.lat) - mercatorLatitude(center.lat)) / d,
  };
}

const isOnScreen = (p: LatLng, view: View) => {
  const { x, y } = toPixel(p, view);
  return x >= 0 && x <= view.width && y >= 0 && y <= view.height;
};

const panned = (view: View, dx: number, dy: number): View => {
  const d = degreesPerPixel(view.zoom);
  return {
    ...view,
    center: { lng: view.center.lng + dx * d, lat: latitudeOf(mercatorLatitude(view.center.lat) - dy * d) },
  };
};

function accessToken(userId: number): string {
  const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const body = `${encode({ alg: "HS256", typ: "JWT" })}.${encode({
    iss: "pickong", sub: String(userId), iat: now, exp: now + 900, token_type: "access",
  })}`;
  return `${body}.${createHmac("sha256", SECRET).update(body).digest("base64url")}`;
}

interface RequestLog {
  url: string;
  ms: number;
  bytes: number;
  /** 운영 nginx처럼 gzip으로 보낼 때의 크기(어림) */
  gzip: number;
}

const requests: RequestLog[] = [];
let userId = SAVER;
const originalFetch = globalThis.fetch;

/** 화면 코드는 같은 출처 경로(/api/v1/…)로 요청하므로 백엔드 주소와 로그인 쿠키를 붙이고, 시간 · 크기를 잽니다. */
async function evalFetch(input: RequestInfo | URL, init?: RequestInit): Promise<Response> {
  const started = performance.now();
  const response = await originalFetch(BASE_URL + String(input), { ...init, headers: { Cookie: `pickong_at=${accessToken(userId)}` } });
  const body = await response.arrayBuffer();
  const ms = performance.now() - started;
  requests.push({ url: String(input), ms, bytes: body.byteLength, gzip: gzipSync(Buffer.from(body)).length });
  return new Response(body, { status: response.status, headers: response.headers });
}

const as = async <T>(id: number, task: () => Promise<T>): Promise<T> => {
  userId = id;
  return task().finally(() => {
    userId = SAVER;
  });
};

type Mode = "cluster" | "representative";
const MODES: Mode[] = ["cluster", "representative"];

/** 지도에 그릴 SYSTEM 장소와 묶음 */
interface SystemLayer {
  places: MapPlace[];
  clusters: PlaceCluster[];
}

const NOTHING_SHOWN: ReadonlySet<string> = new Set();

/**
 * 화면(MyMapView)이 SYSTEM 층에 보내는 요청과 고르는 규칙. 화면이 바뀌면 여기도 같이 바꿉니다.
 * cluster는 숫자 묶음을 쓰던 때의 요청입니다. excluded는 저장 · 게시물 핀으로 그리는 장소, shown은 바로 앞 화면에서 그리던 장소입니다.
 */
async function fetchSystem(view: View, mode: Mode, excluded: ReadonlySet<string> = NOTHING_SHOWN, shown = NOTHING_SHOWN): Promise<SystemLayer> {
  const area = quantizePlaceBounds(boundsOf(view));
  const level = systemPlaceView(view.zoom);
  if (level === "hidden") return { places: [], clusters: [] };
  const filter = { category: null, system: true, excludeSaved: true };
  if (level === "all") return { places: await placeApi.listInBounds(area, filter), clusters: [] };
  const zoom = mapGridZoom(view.zoom);
  if (mode === "cluster") return placeApi.inBounds(area, { ...filter, zoom });
  const cells = await placeApi.representatives(area, { category: null, zoom });
  return { places: pickRepresentatives(cells, { bounds: boundsOf(view), usable: (p) => !excluded.has(p.id), shown }), clusters: [] };
}

/** 이 화면에서 SYSTEM 묶음 한 칸의 크기(도) */
const systemCell = (view: View) => mapGridCellSize(mapGridZoom(view.zoom));

/** 서버가 묶을 때 읽는 범위 안인지 */
function inSystemRange(p: LatLng, view: View): boolean {
  const area = quantizePlaceBounds(boundsOf(view));
  const cell = systemCell(view);
  const x = Math.floor(p.lng / cell);
  const y = Math.floor(mercatorLatitude(p.lat) / cell);
  return x >= Math.floor(area.west / cell) && x <= Math.floor(area.east / cell)
    && y >= Math.floor(mercatorLatitude(area.south) / cell) && y <= Math.floor(mercatorLatitude(area.north) / cell);
}

const cellKey = (p: LatLng, cell: number) => `${Math.floor(p.lng / cell)}:${Math.floor(mercatorLatitude(p.lat) / cell)}`;

const diameterOf = (m: MapMarker) =>
  m.tone === "cluster" ? 24 + Math.min(m.label?.length ?? 0, 4) * 4 : m.tone === "place" ? 24 : 28;

interface Drawn {
  view: View;
  markers: MapMarker[];
  system: SystemLayer;
  duplicates: number;
  /** 복합 건물 핀 안에 든 장소 id */
  inBuildings: ReadonlySet<string>;
}

async function draw(view: View, saved: SavedPlace[], mode: Mode, before?: Drawn): Promise<Drawn> {
  const bounds = boundsOf(view);
  const feed = await postApi.feedPlacesInBounds(quantizePlaceBounds(bounds), null);
  const excluded = new Set([...saved.map((s) => s.place.id), ...feed.map((f) => f.place.id)]);
  const system = await fetchSystem(view, mode, excluded, new Set(before?.system.places.map((p) => p.id)));
  const nearby = nearbyToShow(feed.map((f) => f.place), system.places, {
    mineOnly: false,
    savedPlaceIds: new Set(saved.map((s) => s.place.id)),
    category: "ALL",
    picked: null,
    focus: null,
  });
  const complex = groupComplexBuildings(
    nearby.places,
    mode === "representative" && systemPlaceView(view.zoom) === "representative" ? nearby.systemIds : undefined,
  );
  const layout = layoutSavedPins(saved, bounds, view.zoom);
  const color = { colorToken: "--color-primary", textColorToken: "--color-on-primary" };
  const markers: MapMarker[] = [
    ...system.clusters.map(toClusterMarker),
    ...complex.singles.map((p): MapMarker => ({ id: `poi:${p.id}`, position: p.location, title: p.name, tone: "place" })),
    ...complex.buildings.map(toBuildingMarker),
    ...layout.clusters.map((c) => toSavedClusterMarker(c, color)),
    ...layout.singles.map((s): MapMarker => ({ id: s.id, position: s.place.location, title: s.place.name, tone: "primary" })),
  ];
  return { view, markers, system, duplicates: nearby.places.length - new Set(nearby.places.map((p) => p.id)).size,
    inBuildings: new Set(complex.buildings.flatMap((b) => b.places.map((p) => p.id))) };
}

/** 다른 마커와 원이 겹치는 마커 비율 (화면 안 마커끼리) */
function overlapRatio({ view, markers }: Drawn): number {
  const shown = markers.filter((m) => isOnScreen(m.position, view)).map((m) => ({ ...toPixel(m.position, view), r: diameterOf(m) / 2 }));
  if (shown.length === 0) return 0;
  const overlapping = shown.filter((a, i) => shown.some((b, j) => i !== j && Math.hypot(a.x - b.x, a.y - b.y) < a.r + b.r));
  return overlapping.length / shown.length;
}

/** 두 화면에 모두 보이는 자리의 마커 중, 다음 화면에서도 같은 자리(2px 이내) · 같은 글자로 남는 비율 */
function keptRatio(before: Drawn, after: Drawn): number | null {
  const common = before.markers.filter((m) => isOnScreen(m.position, before.view) && isOnScreen(m.position, after.view));
  if (common.length === 0) return null;
  const next = after.markers.map((m) => ({ m, at: toPixel(m.position, after.view) }));
  const kept = common.filter((m) => {
    const at = toPixel(m.position, after.view);
    return next.some((n) => n.m.tone === m.tone && n.m.label === m.label && Math.hypot(n.at.x - at.x, n.at.y - at.y) <= 2);
  });
  return kept.length / common.length;
}

/**
 * 두 화면에 모두 보이는 자리의 마커 중 다시 그리지 않는 비율. 지도는 id · 좌표 · 모습이 완전히 같은 마커만 그대로 둡니다(markerDiff).
 * keptRatio와 달리 눈에 안 보이는 좌표 끝자리 차이도 다시 그린 것으로 셉니다.
 */
function reusedRatio(before: Drawn, after: Drawn): number | null {
  const common = before.markers.filter((m) => isOnScreen(m.position, before.view) && isOnScreen(m.position, after.view));
  if (common.length === 0) return null;
  const key = (m: MapMarker) => JSON.stringify([m.id, m.position.lat, m.position.lng, m.tone, m.label, m.title]);
  const next = new Set(after.markers.map(key));
  return common.filter((m) => next.has(key(m))).length / common.length;
}

/** 칸마다 SYSTEM 장소 수 */
function countsByCell({ places, clusters }: SystemLayer, cell: number): Map<string, number> {
  const counts = new Map<string, number>();
  const add = (p: LatLng, n: number) => counts.set(cellKey(p, cell), (counts.get(cellKey(p, cell)) ?? 0) + n);
  for (const p of places) add(p.location, 1);
  for (const c of clusters) add(c.location, c.count);
  return counts;
}

/** 두 화면에 모두 나온 칸 중 장소 수가 다른 칸. 칸 크기가 다르면 비교할 수 없어 null */
function changedCells(before: Drawn, after: Drawn): { compared: number; changed: number } | null {
  const cell = systemCell(before.view);
  if (cell !== systemCell(after.view) || systemPlaceView(before.view.zoom) !== "representative") return null;
  const a = countsByCell(before.system, cell);
  const b = countsByCell(after.system, cell);
  const shared = [...a.keys()].filter((key) => b.has(key));
  return { compared: shared.length, changed: shared.filter((key) => a.get(key) !== b.get(key)).length };
}

/** 화면 안에 장소(내 저장 제외)가 있는 칸 중 마커가 하나라도 보이는 칸. edge는 화면에 일부만 걸친 칸 */
function coverage({ view, markers }: Drawn, spots: readonly LatLng[]) {
  const bounds = boundsOf(view);
  const cell = systemCell(view);
  const withPlaces = new Set(spots.filter((p) => inBounds(p, bounds)).map((p) => cellKey(p, cell)));
  const marked = new Set(markers.filter((m) => isOnScreen(m.position, view)).map((m) => cellKey(m.position, cell)));
  const isEdge = (key: string) => {
    const [x, y] = key.split(":").map(Number);
    return x * cell < bounds.west || (x + 1) * cell > bounds.east || y * cell < mercatorLatitude(bounds.south) || (y + 1) * cell > mercatorLatitude(bounds.north);
  };
  const cells = [...withPlaces];
  const edge = cells.filter(isEdge);
  return { cells: cells.length, empty: cells.filter((k) => !marked.has(k)).length, edgeCells: edge.length, edgeEmpty: edge.filter((k) => !marked.has(k)).length };
}

/** 확대해도 화면 안인 SYSTEM 장소가 확대 뒤에 어떻게 되는지: 그대로 보임 · 복합 건물 핀에 들어감 · 지도에서 없어짐 */
function afterZoomIn(before: Drawn, after: Drawn) {
  const ids = before.system.places.filter((p) => isOnScreen(p.location, before.view) && isOnScreen(p.location, after.view)).map((p) => p.id);
  const now = new Set(after.system.places.map((p) => p.id));
  const inBuilding = ids.filter((id) => after.inBuildings.has(id)).length;
  const gone = ids.filter((id) => !now.has(id)).length;
  return { zoomInPlaces: ids.length, zoomInBuilding: inBuilding, zoomInGone: gone };
}

const clusterOnScreen = (c: PlaceCluster, view: View) => isOnScreen(c.location, view);
const overlapsScreen = (c: PlaceCluster, view: View) => {
  const b = boundsOf(view);
  return c.bounds.west <= b.east && c.bounds.east >= b.west && c.bounds.south <= b.north && c.bounds.north >= b.south;
};

interface ViewRow extends ReturnType<typeof coverage>, ReturnType<typeof afterZoomIn> {
  region: string;
  width: number;
  height: number;
  zoom: number;
  /** 화면 안에 보이는 마커 */
  markers: number;
  /** 화면 밖까지 지도에 붙인 마커 */
  markersDrawn: number;
  systemClusters: number;
  systemSingles: number;
  overlap: number | null;
  keptOnPan: number | null;
  reusedOnPan: number | null;
  keptOnZoomIn: number | null;
  duplicatePlaces: number;
  savedCountedAgain: number;
  cellPixels: number | null;
  panComparedCells: number;
  panChangedCells: number;
  panCellSizeChanged: number;
  clustersOffScreen: number;
  clustersOffScreenWithPlacesOnScreen: number;
  largestCount: string;
}

interface RequestRow {
  mode: Mode;
  region: string;
  zoom: number;
  n: number;
  p50: number | null;
  p95: number | null;
  max: number | null;
  bytes: number;
  gzip: number;
  url: string;
  ms: number[];
}

const sum = (values: number[]) => values.reduce((a, b) => a + b, 0);
const mean = (values: number[]) => (values.length ? sum(values) / values.length : null);
const percentile = (values: number[], p: number) => {
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1)];
};
const round = (n: number | null, digits = 3) => (n === null ? null : Number(n.toFixed(digits)));

describe.skipIf(!BASE_URL)("지도 조회 측정", () => {
  beforeAll(() => {
    if (!OUT_DIR || SECRET.length < 32) throw new Error("MAP_EVAL_OUT과 MAP_EVAL_JWT_SECRET(32자 이상)이 필요해요.");
    mkdirSync(OUT_DIR, { recursive: true });
    vi.stubEnv("NEXT_PUBLIC_NAVER_MAP_GL", "1"); // 화면 좌표를 GL 줌으로 계산합니다
    globalThis.fetch = evalFetch as typeof fetch;
  });
  afterAll(() => {
    vi.unstubAllEnvs();
    globalThis.fetch = originalFetch;
  });

  const write = (name: string, value: unknown) => writeFileSync(join(OUT_DIR, name), JSON.stringify(value, null, 1) + "\n");

  it.each(MODES)("화면별 마커와 묶음 (%s)", { timeout: 600_000 }, async (mode) => {
    const spots: LatLng[] = DUMP
      ? readFileSync(DUMP, "utf8").trim().split("\n").map((line) => JSON.parse(line)).filter((p) => !p.saved).map(({ lat, lng }) => ({ lat, lng }))
      : [];
    const saved = await savedPlaceApi.list();
    const rows: ViewRow[] = [];
    for (const region of REGIONS) {
      for (const screen of SCREENS) {
        for (const zoom of ZOOMS) {
          const view: View = { center: region.center, zoom, ...screen };
          const now = await draw(view, saved, mode);
          const plain = await as(PLAIN, () => fetchSystem(view, mode));
          const right = await draw(panned(view, screen.width / 4, 0), saved, mode, now);
          const down = await draw(panned(view, 0, screen.height / 4), saved, mode, now);
          const deeper = await draw({ ...view, zoom: zoom + 1 }, saved, mode, now);

          // 저장 장소가 SYSTEM 숫자에 또 세어진 수: 묶음 칸마다 (칸 안 저장 장소) - (저장이 없는 회원의 수 - 내 수)
          const cell = systemCell(view);
          const mine = countsByCell(now.system, cell);
          const others = countsByCell(plain, cell);
          const savedInCells = new Map<string, number>();
          for (const s of saved) {
            if (!inSystemRange(s.place.location, view)) continue;
            const key = cellKey(s.place.location, cell);
            savedInCells.set(key, (savedInCells.get(key) ?? 0) + 1);
          }
          const clusterCells = new Set(now.system.clusters.map((c) => cellKey(c.location, cell)));
          const savedCountedAgain = sum(
            [...clusterCells].map((key) => (savedInCells.get(key) ?? 0) - ((others.get(key) ?? 0) - (mine.get(key) ?? 0))),
          );

          const moves = [changedCells(now, right), changedCells(now, down)].filter((m) => m !== null);
          rows.push({
            region: region.name, ...screen, zoom,
            ...coverage(now, spots),
            ...afterZoomIn(now, deeper),
            markers: now.markers.filter((m) => isOnScreen(m.position, view)).length,
            markersDrawn: now.markers.length,
            systemClusters: now.system.clusters.length,
            systemSingles: now.system.places.length,
            overlap: round(overlapRatio(now)),
            keptOnPan: round(mean([keptRatio(now, right), keptRatio(now, down)].filter((k) => k !== null))),
            reusedOnPan: round(mean([reusedRatio(now, right), reusedRatio(now, down)].filter((k) => k !== null))),
            keptOnZoomIn: round(keptRatio(now, deeper)),
            duplicatePlaces: now.duplicates,
            savedCountedAgain,
            cellPixels: round(cell / degreesPerPixel(zoom), 1),
            panComparedCells: sum(moves.map((m) => m.compared)),
            panChangedCells: sum(moves.map((m) => m.changed)),
            panCellSizeChanged: systemPlaceView(zoom) === "representative" ? 2 - moves.length : 0,
            clustersOffScreen: now.system.clusters.filter((c) => !clusterOnScreen(c, view)).length,
            clustersOffScreenWithPlacesOnScreen: now.system.clusters.filter((c) => !clusterOnScreen(c, view) && overlapsScreen(c, view)).length,
            largestCount: formatClusterCount(Math.max(0, ...now.system.clusters.map((c) => c.count))),
          });
        }
      }
    }
    write(`views-${mode}.json`, rows);

    const summary = ZOOMS.map((zoom) => {
      const of = rows.filter((r) => r.zoom === zoom);
      const compared = sum(of.map((r) => r.panComparedCells));
      const present = (values: (number | null)[]) => values.filter((v) => v !== null);
      return {
        zoom,
        views: of.length,
        markers: round(mean(of.map((r) => r.markers)), 1),
        markersDrawn: round(mean(of.map((r) => r.markersDrawn)), 1),
        coverage: round(1 - sum(of.map((r) => r.empty)) / sum(of.map((r) => r.cells))),
        edgeEmpty: round(sum(of.map((r) => r.edgeEmpty)) / sum(of.map((r) => r.edgeCells))),
        overlap: round(mean(of.map((r) => r.overlap ?? 0))),
        keptOnPan: round(mean(present(of.map((r) => r.keptOnPan)))),
        reusedOnPan: round(mean(present(of.map((r) => r.reusedOnPan)))),
        keptOnZoomIn: round(mean(present(of.map((r) => r.keptOnZoomIn)))),
        zoomInPlaces: sum(of.map((r) => r.zoomInPlaces)),
        zoomInBuilding: sum(of.map((r) => r.zoomInBuilding)),
        zoomInGone: sum(of.map((r) => r.zoomInGone)),
        duplicatePlaces: sum(of.map((r) => r.duplicatePlaces)),
        savedCountedAgain: zoom < 17 ? sum(of.map((r) => r.savedCountedAgain)) : 0,
        panComparedCells: compared,
        panChangedCells: compared ? round(sum(of.map((r) => r.panChangedCells)) / compared) : null,
        clustersOffScreen: sum(of.map((r) => r.clustersOffScreen)),
        clustersOffScreenWithPlacesOnScreen: sum(of.map((r) => r.clustersOffScreenWithPlacesOnScreen)),
      };
    });
    write(`views-summary-${mode}.json`, summary);
    console.table(summary);
  });

  it("같은 줌 · 같은 화면에서 칸 크기", () => {
    // 전국(위도 33~38.5, 경도 126~129.5)에 고르게 놓은 2,000개 위치. 난수를 쓰지 않아 늘 같은 값입니다.
    const at = (i: number): LatLng => ({ lat: 33 + ((i * 0.618034) % 1) * 5.5, lng: 126 + ((i * 0.754878) % 1) * 3.5 });
    const rows = SCREENS.flatMap((screen) => [12, 13, 14, 14.5, 15, 15.5, 16, 16.9].map((zoom) => {
      const sizes: Record<string, number> = {};
      for (let i = 0; i < 2000; i++) {
        const px = (systemCell({ center: at(i), zoom, ...screen }) / degreesPerPixel(zoom)).toFixed(0);
        sizes[px] = (sizes[px] ?? 0) + 1;
      }
      return { screen: `${screen.width}x${screen.height}`, zoom, sizes };
    }));
    write("cell-sizes.json", rows);
    console.table(rows.map((r) => ({ ...r, sizes: JSON.stringify(r.sizes) })));
  });

  it("응답 시간과 크기 (두 방식을 번갈아 요청)", { timeout: 3_600_000 }, async () => {
    const rows: RequestRow[] = [];
    for (const region of REGIONS) {
      for (const zoom of ZOOMS) {
        const view: View = { center: region.center, zoom, ...SCREENS[0] };
        for (let i = 0; i < 3; i++) for (const mode of MODES) await fetchSystem(view, mode);
        requests.length = 0;
        for (let i = 0; i < REPEATS; i++) for (const mode of MODES) await fetchSystem(view, mode);
        MODES.forEach((mode, offset) => {
          const own = requests.filter((_, i) => i % MODES.length === offset);
          const ms = own.map((r) => r.ms);
          rows.push({
            mode, region: region.name, zoom, n: ms.length,
            p50: round(percentile(ms, 50), 1), p95: round(percentile(ms, 95), 1), max: round(Math.max(...ms), 1),
            bytes: own[0].bytes, gzip: own[0].gzip, url: own[0].url, ms: ms.map((v) => Number(v.toFixed(2))),
          });
        });
      }
    }
    write("requests.json", rows);
    const summary = MODES.flatMap((mode) => [...ZOOMS, "12~16" as const].map((zoom) => {
      const of = rows.filter((r) => r.mode === mode && (zoom === "12~16" ? r.zoom < 17 : r.zoom === zoom));
      const all = of.flatMap((r) => r.ms);
      return {
        mode, zoom, n: all.length,
        p50: round(percentile(all, 50), 1), p95: round(percentile(all, 95), 1), p99: round(percentile(all, 99), 1),
        meanBytes: Math.round(mean(of.map((r) => r.bytes))!), maxBytes: Math.max(...of.map((r) => r.bytes)),
        meanGzip: Math.round(mean(of.map((r) => r.gzip))!), maxGzip: Math.max(...of.map((r) => r.gzip)),
      };
    }));
    write("requests-summary.json", summary);
    console.table(summary);
  });
});

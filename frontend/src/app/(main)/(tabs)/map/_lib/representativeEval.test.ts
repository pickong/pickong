import { createHash, createHmac } from "node:crypto";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { gzipSync } from "node:zlib";
import { beforeAll, describe, expect, it } from "vitest";
import { quantizePlaceBounds } from "@/entities/place";
import { distanceMeters, inBounds, type LatLng, type LatLngBounds } from "@/shared/lib/geo";
import { mapGridCellSize, mercatorLatitude } from "./savedPinClusters";

/**
 * 격자 대표 장소 방식 비교 실험 (서비스 코드가 아닙니다). 평소에는 건너뜁니다. 실행 방법은 backend/scripts/map-eval/README.md
 * - 방식 비교: DB에서 내려받은 장소(MAP_EVAL_DUMP)로 고르는 규칙을 계산하는 오프라인 재현
 * - 서버 대조 · 응답 시간: 실험용 서버(MapEvalServer, MAP_EVAL_URL)에 실제로 보내는 HTTP 요청
 * 순위는 고정 값(public_id, 또는 md5)이라 인기와 관계없습니다.
 */
const DUMP = process.env.MAP_EVAL_DUMP;
const BASE_URL = process.env.MAP_EVAL_URL;
const SECRET = process.env.MAP_EVAL_JWT_SECRET ?? "";
const OUT_DIR = process.env.MAP_EVAL_OUT ?? "";
const REPEATS = Number(process.env.MAP_EVAL_REPEATS ?? 20);
const SAVER = 900001;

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
const SCREENS = [
  { width: 480, height: 594 }, { width: 390, height: 594 }, { width: 480, height: 830 }, { width: 360, height: 390 },
];
const ZOOMS = [12, 13, 14, 15, 16, 17];
/** 화면 전체 Top-K의 K. 줌별 목표 노출 개수(8~15 · 15~25 · 20~30 · 25~40)의 위쪽 값 */
const TOP_K: Record<number, number> = { 12: 15, 13: 15, 14: 25, 15: 25, 16: 30, 17: 40, 18: 40 };

interface View { center: LatLng; zoom: number; width: number; height: number }
const degreesPerPixel = (zoom: number) => 360 / 512 / 2 ** zoom;
const latitudeOf = (m: number) => (Math.atan(Math.exp((m * Math.PI) / 180)) * 360) / Math.PI - 90;

function boundsOf({ center, zoom, width, height }: View, margin = 0): LatLngBounds {
  const d = degreesPerPixel(zoom);
  const y = mercatorLatitude(center.lat);
  const dx = (width / 2 + margin) * d;
  const dy = (height / 2 + margin) * d;
  return { west: center.lng - dx, east: center.lng + dx, south: latitudeOf(y - dy), north: latitudeOf(y + dy) };
}
const panned = (view: View, dx: number, dy: number): View => {
  const d = degreesPerPixel(view.zoom);
  return { ...view, center: { lng: view.center.lng + dx * d, lat: latitudeOf(mercatorLatitude(view.center.lat) - dy * d) } };
};
const toPixel = (p: LatLng, { center, zoom, width, height }: View) => {
  const d = degreesPerPixel(zoom);
  return { x: width / 2 + (p.lng - center.lng) / d, y: height / 2 - (mercatorLatitude(p.lat) - mercatorLatitude(center.lat)) / d };
};

interface Spot { id: string; name: string; address: string; location: LatLng; category: string; saved: boolean; feed: boolean; rank: string }

/** 줌마다 칸 → 순위대로 놓은 장소 */
class Grid {
  private readonly byZoom = new Map<number, Map<string, Spot[]>>();
  constructor(readonly spots: readonly Spot[]) {}
  at(gridZoom: number): Map<string, Spot[]> {
    let cells = this.byZoom.get(gridZoom);
    if (!cells) {
      cells = new Map();
      for (const s of this.spots) {
        const key = cellOf(s.location, gridZoom);
        const list = cells.get(key);
        if (list) list.push(s);
        else cells.set(key, [s]);
      }
      for (const list of cells.values()) list.sort((a, b) => (a.rank < b.rank ? -1 : 1));
      this.byZoom.set(gridZoom, cells);
    }
    return cells;
  }
}
const cellOf = (p: LatLng, gridZoom: number) => {
  const cell = mapGridCellSize(gridZoom);
  return `${Math.floor(p.lng / cell)}:${Math.floor(mercatorLatitude(p.lat) / cell)}`;
};
/** 서버가 읽는 칸: 요청 범위(소수 셋째 자리로 넓힘)에 걸친 칸 전체 */
function cellsOf(view: View, gridZoom: number, grid: Grid): [string, Spot[]][] {
  const area = quantizePlaceBounds(boundsOf(view));
  const [x0, y0] = cellOf({ lng: area.west, lat: area.south }, gridZoom).split(":").map(Number);
  const [x1, y1] = cellOf({ lng: area.east, lat: area.north }, gridZoom).split(":").map(Number);
  const found: [string, Spot[]][] = [];
  for (let x = x0; x <= x1; x++) for (let y = y0; y <= y1; y++) {
    const list = grid.at(gridZoom).get(`${x}:${y}`);
    if (list) found.push([`${x}:${y}`, list]);
  }
  return found;
}

/** 한 방식이 한 화면에서 그리는 SYSTEM 대표 장소와, 서버가 돌려준 장소 수. shown은 바로 앞 화면에서 보이던 장소입니다(유지 방식만 사용) */
interface Picked { places: Spot[]; returned: number }
type Strategy = (view: View, grid: Grid, shown: ReadonlySet<Spot>) => Picked;

const perCell = (offset: number, pick: (list: Spot[], view: View, shown: ReadonlySet<Spot>) => { draw: Spot[]; returned: number }): Strategy =>
  (view, grid, shown) => {
    const parts = cellsOf(view, view.zoom + offset, grid).map(([, list]) => pick(list, view, shown));
    return { places: parts.flatMap((p) => p.draw), returned: parts.reduce((a, p) => a + p.returned, 0) };
  };
const visible = (s: Spot, view: View) => inBounds(s.location, boundsOf(view));
const wholeCell = (n: number, offset = 0) => perCell(offset, (list) => ({ draw: list.slice(0, n), returned: Math.min(n, list.length) }));
const clipped = (area: (view: View) => LatLngBounds, offset = 0) => perCell(offset, (list, view) => {
  const first = list.find((s) => inBounds(s.location, area(view)));
  return { draw: first ? [first] : [], returned: first ? 1 : 0 };
});
/** 후보 n곳을 받아 화면에서 고름: 1위가 화면 밖이면 화면 안에서 순위가 가장 높은 후보 */
const candidates = (n: number, offset = 0) => perCell(offset, (list, view) => {
  const top = list.slice(0, n);
  return { draw: [top.find((s) => visible(s, view)) ?? top[0]], returned: top.length };
});
/** 후보 방식 + 이미 보이던 대표가 화면 안에 남아 있으면 그대로 둠 */
const sticky = (n: number, offset = 0) => perCell(offset, (list, view, shown) => {
  const top = list.slice(0, n);
  const kept = list.find((s) => shown.has(s) && visible(s, view));
  return { draw: [kept ?? top.find((s) => visible(s, view)) ?? top[0]], returned: top.length };
});
/** 서버가 칸 전체 1위와 요청 범위 안 1위를 함께 돌려줌 (edge_pair.sql). clientCheck면 1위가 화면 안일 때 다른 하나를 그리지 않음 */
const edgePair = (offset = 0) => perCell(offset, (list, view) => {
  const inner = list.find((s) => inBounds(s.location, quantizePlaceBounds(boundsOf(view))));
  const draw = [...new Set([list[0], ...(inner ? [inner] : [])])];
  return { draw, returned: draw.length };
});

/** 요청 범위 안에 통째로 들어온 칸은 1곳, 걸친 칸만 후보 n곳을 받는 경우 */
const edgeCandidates = (n: number): Strategy => (view, grid) => {
  const area = quantizePlaceBounds(boundsOf(view));
  const cell = mapGridCellSize(view.zoom);
  const parts = cellsOf(view, view.zoom, grid).map(([key, list]) => {
    const [x, y] = key.split(":").map(Number);
    const inside = x * cell >= area.west && (x + 1) * cell <= area.east && latitudeOf(y * cell) >= area.south && latitudeOf((y + 1) * cell) <= area.north;
    const top = list.slice(0, inside ? 1 : n);
    return { draw: top.find((s) => visible(s, view)) ?? top[0], returned: top.length };
  });
  return { places: parts.map((p) => p.draw), returned: sum(parts.map((p) => p.returned)) };
};

const STRATEGIES: Record<string, Strategy> = {
  "B 화면 Top-K": (view, grid) => {
    const area = quantizePlaceBounds(boundsOf(view));
    const all = cellsOf(view, view.zoom, grid).flatMap(([, l]) => l).filter((s) => inBounds(s.location, area));
    const places = all.sort((a, b) => (a.rank < b.rank ? -1 : 1)).slice(0, TOP_K[view.zoom]);
    return { places, returned: places.length };
  },
  "C 칸 Top-1 (칸 전체)": wholeCell(1),
  "D 칸 Top-2 (칸 전체)": wholeCell(2),
  "E 칸 Top-3 (칸 전체)": wholeCell(3),
  "화면 안만 (요청 범위로 자름)": clipped((v) => quantizePlaceBounds(boundsOf(v))),
  "화면 안만 (정확한 화면)": clipped((v) => boundsOf(v)),
  "여유 영역 45px": clipped((v) => boundsOf(v, 45)),
  "후보 3 중 화면 안": candidates(3),
  "후보 5 중 화면 안": candidates(5),
  "후보 10 중 화면 안": candidates(10),
  "가장자리 칸만 후보 5": edgeCandidates(5),
  "가장자리 칸만 후보 10": edgeCandidates(10),
  "기존 유지 + 후보 3": sticky(3),
  "기존 유지 + 후보 5": sticky(5),
  "기존 유지 + 후보 10": sticky(10),
  "서버가 2곳 (칸 1위 + 범위 안 1위)": edgePair(),
  "큰 칸(182px) Top-1": wholeCell(1, -1),
  "큰 칸 Top-2": wholeCell(2, -1),
  "큰 칸 Top-3": wholeCell(3, -1),
  "큰 칸 후보 5 중 화면 안": candidates(5, -1),
  "큰 칸 후보 10 중 화면 안": candidates(10, -1),
};

const mean = (v: number[]) => (v.length ? v.reduce((a, b) => a + b, 0) / v.length : NaN);
const sum = (v: number[]) => v.reduce((a, b) => a + b, 0);
const round = (n: number, digits = 3) => (Number.isNaN(n) ? null : Number(n.toFixed(digits)));
const percentile = (v: number[], p: number) => [...v].sort((a, b) => a - b)[Math.min(v.length - 1, Math.ceil((p / 100) * v.length) - 1)];

const NONE: ReadonlySet<Spot> = new Set();

/** 보이던 곳 중 다음 화면에서도 화면 안인데, 계속 보이는 비율과 사라진 수 */
function kept(before: Picked, view: View, after: Picked, next: View) {
  const common = before.places.filter((s) => visible(s, view) && visible(s, next));
  const now = new Set(after.places);
  const stay = common.filter((s) => now.has(s)).length;
  return { ratio: common.length ? stay / common.length : null, removed: common.length - stay };
}

/** 이름표 어림 크기: 글자당 11px(최대 100px) × 14px, 24px 아이콘 바로 아래. 순위대로 놓고 겹치면 이름표를 뺍니다 */
function labelRatio(places: Spot[], view: View): number | null {
  const boxes: { x0: number; x1: number; y0: number; y1: number }[] = [];
  const icons = places.map((s) => ({ s, ...toPixel(s.location, view) }));
  let placed = 0;
  for (const { s, x, y } of [...icons].sort((a, b) => (a.s.rank < b.s.rank ? -1 : 1))) {
    const w = Math.min(s.name.length * 11, 100) / 2;
    const box = { x0: x - w, x1: x + w, y0: y + 12, y1: y + 26 };
    const hits = boxes.some((b) => box.x0 < b.x1 && box.x1 > b.x0 && box.y0 < b.y1 && box.y1 > b.y0)
      || icons.some((i) => i.s !== s && i.x + 12 > box.x0 && i.x - 12 < box.x1 && i.y + 12 > box.y0 && i.y - 12 < box.y1);
    if (!hits) {
      placed++;
      boxes.push(box);
    }
  }
  return places.length ? placed / places.length : null;
}

function measure(strategy: Strategy, view: View, grid: Grid) {
  const now = strategy(view, grid, NONE);
  const onScreen = now.places.filter((s) => visible(s, view));
  const shown = new Set(onScreen);
  const right = panned(view, view.width / 4, 0);
  const down = panned(view, 0, view.height / 4);
  const moves = [right, down].map((next) => kept(now, view, strategy(next, grid, shown), next));
  const deeper = { ...view, zoom: view.zoom + 1 };
  const zoomed = kept(now, view, strategy(deeper, grid, shown), deeper);

  // 표시율은 방식의 칸 크기와 관계없이 91px 칸으로 비교합니다. 화면 안에 장소가 있는 칸 중 대표가 하나라도 보이는 칸
  const bounds = boundsOf(view);
  const covered = new Set(onScreen.map((s) => cellOf(s.location, view.zoom)));
  const withPlaces = cellsOf(view, view.zoom, grid)
    .map(([key, list]) => ({ key, inside: list.filter((s) => inBounds(s.location, bounds)).length, total: list.length }))
    .filter((c) => c.inside > 0);
  const empty = withPlaces.filter((c) => !covered.has(c.key));

  // 끌기: 60px씩 오른쪽으로 8번 갔다가 같은 길로 돌아옴. 단계마다 화면 안에 남아 있는데 사라진 장소
  let state = now;
  let at = view;
  let removed = 0;
  let steps = 0;
  let draggedZoom: number | null = null;
  let draggedZoomReset: number | null = null;
  for (const dx of [...Array(8).fill(60), ...Array(8).fill(-60)]) {
    const next = panned(at, dx, 0);
    const after = strategy(next, grid, new Set(state.places.filter((s) => visible(s, at))));
    removed += kept(state, at, after, next).removed;
    steps++;
    state = after;
    at = next;
    // 가장 멀리 끌고 간 곳에서 확대: 그때 보이던 곳 중 계속 보이는 비율 (유지 방식은 기억을 이어 가는 경우 / 줌이 바뀌면 지우는 경우)
    if (steps === 8) {
      const closer = { ...at, zoom: at.zoom + 1 };
      const seen = new Set(state.places.filter((s) => visible(s, next)));
      draggedZoom = kept(state, at, strategy(closer, grid, seen), closer).ratio;
      draggedZoomReset = kept(state, at, strategy(closer, grid, NONE), closer).ratio;
    }
  }
  const back = new Set(state.places.filter((s) => visible(s, view)));

  const pixels = onScreen.map((s) => toPixel(s.location, view));
  const overlapping = pixels.filter((a, i) => pixels.some((b, j) => i !== j && Math.hypot(a.x - b.x, a.y - b.y) < 24)).length;
  const sameBuilding = onScreen.filter((a) => onScreen.some((b) => a !== b && a.address !== "" && a.address === b.address && distanceMeters(a.location, b.location) <= 10)).length;
  return {
    markers: onScreen.length,
    drawn: now.places.length,
    returned: now.returned,
    cells: withPlaces.length,
    emptyCells: empty.length,
    emptyBig: empty.filter((c) => c.inside >= 5).length,
    hiddenPlaces: sum(empty.map((c) => c.inside)),
    keptPan: moves.map((m) => m.ratio).filter((r) => r !== null),
    keptZoom: zoomed.ratio,
    draggedZoom,
    draggedZoomReset,
    dragRemoved: removed / steps,
    returnSame: onScreen.length ? onScreen.filter((s) => back.has(s)).length / onScreen.length : null,
    overlap: onScreen.length ? overlapping / onScreen.length : null,
    labels: labelRatio(onScreen, view),
    sameBuilding: onScreen.length ? sameBuilding / onScreen.length : null,
    feedPicked: onScreen.filter((s) => s.feed).length,
  };
}

const write = (name: string, value: unknown) => writeFileSync(join(OUT_DIR, name), JSON.stringify(value, null, 1) + "\n");
const VIEWS = REGIONS.flatMap((region) => SCREENS.flatMap((screen) => ZOOMS.map((zoom) => ({ region: region.name, center: region.center, zoom, ...screen }))));

/** psql이 만든 JSON 줄: {id, name, address, lng, lat, category, saved, feed} */
const loadSpots = (seed: number): Spot[] =>
  readFileSync(DUMP!, "utf8").trim().split("\n").map((line) => {
    const { lng, lat, ...rest } = JSON.parse(line);
    return { ...rest, location: { lng, lat }, rank: seed === 0 ? rest.id : createHash("md5").update(`${seed}:${rest.id}`).digest("hex") } as Spot;
  });
const eligible = (spots: Spot[]) => spots.filter((s) => !s.saved);

describe.skipIf(!DUMP)("대표 장소 방식 비교", () => {
  beforeAll(() => {
    mkdirSync(OUT_DIR, { recursive: true });
  });

  it("고르는 방식별 지표 (순위 5벌)", { timeout: 3_600_000 }, () => {
    const rows: (ReturnType<typeof measure> & { strategy: string; seed: number; zoom: number })[] = [];
    for (let seed = 0; seed < 5; seed++) {
      const grid = new Grid(eligible(loadSpots(seed)));
      for (const [strategy, pick] of Object.entries(STRATEGIES)) {
        for (const view of VIEWS) rows.push({ strategy, seed, zoom: view.zoom, ...measure(pick, view, grid) });
      }
    }
    const numbers = (list: typeof rows, f: (r: (typeof rows)[number]) => number | null) => list.map(f).filter((v) => v !== null);
    const summary = Object.keys(STRATEGIES).flatMap((strategy) => [...ZOOMS, "전체" as const].map((zoom) => {
      const of = rows.filter((r) => r.strategy === strategy && (zoom === "전체" || r.zoom === zoom));
      const cover = (list: typeof rows) => 1 - sum(list.map((r) => r.emptyCells)) / sum(list.map((r) => r.cells));
      const seeds = [0, 1, 2, 3, 4].map((seed) => cover(of.filter((r) => r.seed === seed)));
      return {
        strategy, zoom, views: of.length,
        markers: round(mean(of.map((r) => r.markers)), 1), markersP5: percentile(of.map((r) => r.markers), 5), markersP95: percentile(of.map((r) => r.markers), 95),
        returned: round(mean(of.map((r) => r.returned)), 1),
        coverage: round(cover(of)), coverageSeeds: [round(Math.min(...seeds)), round(Math.max(...seeds))],
        emptyCellsPerView: round(mean(of.map((r) => r.emptyCells)), 2), emptyWith5PlusPerView: round(mean(of.map((r) => r.emptyBig)), 2),
        hiddenPlacesPerView: round(mean(of.map((r) => r.hiddenPlaces)), 1),
        keptPan: round(mean(of.flatMap((r) => r.keptPan))), keptZoom: round(mean(numbers(of, (r) => r.keptZoom))),
        keptZoomAfterDrag: round(mean(numbers(of, (r) => r.draggedZoom))), keptZoomAfterDragReset: round(mean(numbers(of, (r) => r.draggedZoomReset))),
        dragRemovedPerStep: round(mean(of.map((r) => r.dragRemoved)), 2), returnSame: round(mean(numbers(of, (r) => r.returnSame))),
        overlap: round(mean(numbers(of, (r) => r.overlap))), labels: round(mean(numbers(of, (r) => r.labels))), sameBuilding: round(mean(numbers(of, (r) => r.sameBuilding))),
      };
    }));
    write("strategies.json", summary);
  });

  it("어떤 카테고리를 특정 줌부터 보일 때 확대 유지율", { timeout: 600_000 }, () => {
    // 줌 15까지 숨기다 16부터 보이는 카테고리가 있을 때. 장소에 생활 소매 구분이 없어 SHOP 전체로 흉내 냅니다(정책 아님)
    const late = (s: Spot) => s.category === "SHOP";
    const spots = eligible(loadSpots(0));
    const cases = { "고정 순위만": spots, "늦게 나오는 카테고리를 뒤 순위로": spots.map((s) => ({ ...s, rank: (late(s) ? "1" : "0") + s.rank })) };
    const rows = Object.entries(cases).map(([name, list]) => {
      const all = new Grid(list);
      const early = new Grid(list.filter((s) => !late(s)));
      const ratios = VIEWS.filter((v) => v.zoom === 15).map((view) => {
        const next = { ...view, zoom: 16 };
        return kept(wholeCell(1)(view, early, NONE), view, wholeCell(1)(next, all, NONE), next).ratio;
      }).filter((r) => r !== null);
      return { name, views: ratios.length, keptZoom15to16: round(mean(ratios)) };
    });
    write("late-category.json", rows);
  });

  it("게시물 장소가 대표로 뽑혔을 때 칸이 비는지", { timeout: 600_000 }, () => {
    // 게시물 장소가 많아진 경우까지 보려고, 실제 게시물 장소와 '장소의 5% · 20%가 게시물'인 가정을 함께 잽니다
    const spots = eligible(loadSpots(0));
    const share = (s: Spot) => parseInt(createHash("md5").update("feed" + s.id).digest("hex").slice(0, 8), 16) / 2 ** 32;
    const cases: Record<string, (s: Spot) => boolean> = { "측정용 게시물": (s) => s.feed, "5% 가정": (s) => share(s) < 0.05, "20% 가정": (s) => share(s) < 0.2 };
    const rows = Object.entries(cases).map(([name, isFeed]) => {
      const grid = new Grid(spots);
      const total = { cells: 0, repIsFeed: 0, noSystemMarker: 0, noMarkerAtAll: 0, doubled: 0 };
      for (const view of VIEWS) {
        const picks = candidates(5)(view, grid, NONE).places.filter((s) => visible(s, view));
        const pins = new Set(spots.filter((s) => isFeed(s) && visible(s, view)).map((s) => cellOf(s.location, view.zoom)));
        for (const s of picks) {
          const key = cellOf(s.location, view.zoom);
          total.cells++;
          if (isFeed(s)) {
            total.repIsFeed++;
            total.noSystemMarker++;
            if (!pins.has(key)) total.noMarkerAtAll++;
          } else if (pins.has(key)) total.doubled++;
        }
      }
      return { name, ...total };
    });
    write("feed-dedupe.json", rows);
  });
});

const token = () => {
  const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const body = `${encode({ alg: "HS256", typ: "JWT" })}.${encode({ iss: "pickong", sub: String(SAVER), iat: now, exp: now + 900, token_type: "access" })}`;
  return `${body}.${createHmac("sha256", SECRET).update(body).digest("base64url")}`;
};
const bboxOf = (view: View) => {
  const b = quantizePlaceBounds(boundsOf(view));
  return [b.west, b.south, b.east, b.north].join(",");
};
async function request(path: string) {
  const started = performance.now();
  const response = await fetch(BASE_URL + "/api/v1" + path, { headers: { Cookie: `pickong_at=${token()}` } });
  const body = Buffer.from(await response.arrayBuffer());
  const ms = performance.now() - started;
  if (!response.ok) throw new Error(`${response.status} ${path} ${body}`);
  return { ms, body };
}
interface ServerPlace { id: string; cell: string; rank: number; name: string }

const API: Record<string, (view: View) => string> = {
  "지금 /places (숫자 묶음)": (v) => `/places?bbox=${bboxOf(v)}&system=true&excludeSaved=true&zoom=${v.zoom}`,
  "대표 n=1": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=1`,
  "대표 n=2": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=2`,
  "대표 n=3": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=3`,
  "대표 n=5": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=5`,
  "대표 n=10": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=10`,
  "서버가 2곳": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=1&sql=edge_pair`,
  "대표 n=5 (LATERAL)": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=5&sql=lateral`,
  "대표 n=1 (DISTINCT ON)": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=1&sql=distinct_on`,
  "대표 n=5 (계산 줄이기 전, md5)": (v) => `/places/eval-representatives?bbox=${bboxOf(v)}&zoom=${v.zoom}&n=5&fast=false&rank=md5`,
};

describe.skipIf(!BASE_URL || !DUMP)("실험용 서버", () => {
  beforeAll(() => {
    mkdirSync(OUT_DIR, { recursive: true });
  });

  it.skipIf(process.env.MAP_EVAL_SCALED === "1")("서버가 고른 후보가 계산한 것과 같은지 · 저장 · 비공개 장소가 없는지", { timeout: 600_000 }, async () => {
    const spots = loadSpots(0);
    const grid = new Grid(eligible(spots));
    const known = new Map(spots.map((s) => [s.id, s]));
    let places = 0;
    for (const view of VIEWS) {
      const path = API["대표 n=10"](view);
      const server = JSON.parse((await request(path)).body.toString()).places as ServerPlace[];
      const again = (await request(path)).body.toString();
      const mine = cellsOf(view, view.zoom, grid).flatMap(([key, list]) => list.slice(0, 10).map((s, i) => `${view.zoom}:${key}|${i + 1}|${s.id}`));
      expect(server.map((p) => `${p.cell}|${p.rank}|${p.id}`).sort()).toEqual(mine.sort());
      expect(JSON.parse(again).places).toEqual(server);
      expect(server.filter((p) => !known.has(p.id) || known.get(p.id)!.saved || p.name.includes("비공개"))).toEqual([]);
      places += server.length;
    }
    write("server-check.json", { views: VIEWS.length, places, mismatched: 0, savedOrPrivate: 0 });
  });

  it("응답 시간과 크기 (번갈아 요청)", { timeout: 3_600_000 }, async () => {
    const names = Object.keys(API);
    const samples: { name: string; zoom: number; ms: number; bytes: number; gzip: number }[] = [];
    for (const region of REGIONS) for (const zoom of ZOOMS) {
      const view: View = { center: region.center, zoom, ...SCREENS[0] };
      for (let i = -3; i < REPEATS; i++) for (const name of names) {
        const { ms, body } = await request(API[name](view));
        if (i >= 0) samples.push({ name, zoom, ms, bytes: body.length, gzip: i === 0 ? gzipSync(body).length : NaN });
      }
    }
    const rows = names.flatMap((name) => [...ZOOMS, "전체" as const].map((zoom) => {
      const of = samples.filter((s) => s.name === name && (zoom === "전체" || s.zoom === zoom));
      const ms = of.map((s) => s.ms);
      return { name, zoom, n: ms.length, p50: round(percentile(ms, 50), 1), p95: round(percentile(ms, 95), 1), p99: round(percentile(ms, 99), 1),
        bytes: Math.round(mean(of.map((s) => s.bytes))), gzip: Math.round(mean(of.map((s) => s.gzip).filter((g) => !Number.isNaN(g)))) };
    }));
    write("api.json", rows);
  });
});

describe.skipIf(!BASE_URL || !DUMP || process.env.MAP_EVAL_SERVICE !== "1")("서비스 API (GET /places/representatives)", () => {
  it("칸 · 후보 · 순서가 계산한 것과 같은지, 저장 · 비공개 장소가 없는지", { timeout: 600_000 }, async () => {
    mkdirSync(OUT_DIR, { recursive: true });
    const spots = loadSpots(0);
    const known = new Map(spots.map((s) => [s.id, s]));
    let places = 0;
    for (const category of [null, "CAFE"]) {
      const grid = new Grid(eligible(spots).filter((s) => !category || s.category === category));
      for (const view of VIEWS) {
        const path = `/places/representatives?bbox=${bboxOf(view)}&zoom=${view.zoom}${category ? `&category=${category}` : ""}`;
        const { cells } = JSON.parse((await request(path)).body.toString()) as { cells: { places: { id: string; name: string }[] }[] };
        const server = cells.map((c) => c.places.map((p) => p.id).join());
        expect(server.sort()).toEqual(cellsOf(view, view.zoom, grid).map(([, list]) => list.slice(0, 5).map((s) => s.id).join()).sort());
        const all = cells.flatMap((c) => c.places);
        expect(all.filter((p) => !known.has(p.id) || known.get(p.id)!.saved || p.name.includes("비공개"))).toEqual([]);
        places += all.length;
      }
    }
    write("service-check.json", { requests: VIEWS.length * 2, places, mismatched: 0, savedOrPrivate: 0 });
  });
});

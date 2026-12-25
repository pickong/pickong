// 대표 장소 SQL 비교: pgbench 지연 시간 · EXPLAIN (ANALYZE, BUFFERS) · 방식끼리 결과가 같은지. 임시 DB 컨테이너 안에서만 실행합니다.
// 사용: node sqlBench.mjs <bench|explain|verify> <DB 이름> <결과 폴더> [방식,방식] [화면당 반복]
import { execFileSync } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

const HERE = import.meta.dirname;
const CONTAINER = process.env.DB_CONTAINER ?? "pickong-map-eval";
const [mode, db, out, only, repeats = "20"] = process.argv.slice(2);
mkdirSync(out, { recursive: true });

export const REGIONS = [
  ["성수", 127.0525, 37.5446], ["강남역", 127.0276, 37.4979], ["홍대", 126.9236, 37.5563], ["잠실", 127.1001, 37.5133],
  ["명동", 126.985, 37.5636], ["대전둔산", 127.3849, 36.3515], ["대전신탄진", 127.4283, 36.4503], ["대전외곽", 127.5, 36.28],
];
const ZOOMS = [12, 13, 14, 15, 16, 17];
const WIDTH = 480, HEIGHT = 594;
const merc = (lat) => (Math.log(Math.tan(((45 + lat / 2) * Math.PI) / 180)) * 180) / Math.PI;
const unmerc = (m) => (Math.atan(Math.exp((m * Math.PI) / 180)) * 360) / Math.PI - 90;

/** 화면이 보내는 것과 같은 범위(소수 셋째 자리로 넓힘)와, 그 범위에 걸친 칸 */
function params([, lng, lat], zoom, extra = {}) {
  const d = 360 / 512 / 2 ** zoom, cell = 2 ** (6 - zoom), scaled = (n) => Number((n * 1000).toFixed(6));
  const vwest = Math.floor(scaled(lng - (WIDTH / 2) * d)) / 1000, veast = Math.ceil(scaled(lng + (WIDTH / 2) * d)) / 1000;
  const vsouth = Math.floor(scaled(unmerc(merc(lat) - (HEIGHT / 2) * d))) / 1000, vnorth = Math.ceil(scaled(unmerc(merc(lat) + (HEIGHT / 2) * d))) / 1000;
  const minx = Math.floor(vwest / cell), maxx = Math.floor(veast / cell), miny = Math.floor(merc(vsouth) / cell), maxy = Math.floor(merc(vnorth) / cell);
  const lats = Array.from({ length: maxy - miny + 2 }, (_, i) => unmerc((miny + i) * cell));
  return { cell, minx, maxx, miny, maxy, vwest, veast, vsouth, vnorth, west: minx * cell - 1e-9, east: (maxx + 1) * cell + 1e-9,
    south: lats[0] - 1e-9, north: lats.at(-1) + 1e-9, lats: `'{${lats.join(",")}}'`, category: "NULL", viewer: 900001, n: 1, ...extra };
}

const read = (name) => readFileSync(join(HERE, name + ".sql"), "utf8");
export const RANKS = {
  md5: "md5(public_id::text)::uuid",
  uuid: "public_id",
  hashint8: "hashint8extended(id, 0)",
  // 카테고리 등급을 앞에 둔 경우의 비용 확인용. 등급 값은 정해진 정책이 아닙니다
  tier: "CASE category WHEN 'EXHIBITION' THEN 1 WHEN 'RESTAURANT' THEN 2 WHEN 'CAFE' THEN 2 ELSE 3 END, md5(public_id::text)::uuid",
};
/** 방식 이름 → SQL. 이름은 파일[-fast][@순위][:n] */
export function build(variant, p) {
  const [, file, fast, rank = "md5", n = "1"] = variant.match(/^(\w+?)(-fast)?(?:@(\w+))?(?::(\d+))?$/);
  const sql = read(file).replace("{{spots}}", () => read(fast ? "_spots_fast" : "_spots").trim()).replace("{{detail}}", () => read("_detail").trim())
    .replaceAll("{{rank}}", file === "lateral" ? RANKS[rank].replace("public_id", "p.public_id").replace("(id", "(p.id") : RANKS[rank]);
  const values = { ...p, n };
  return sql.replace(/--.*$/gm, "").replace(/(?<!:):([a-z]+)/g, (_, key) => { if (!(key in values)) throw new Error(key); return values[key]; }).replace(/\s*\n\s*/g, " ").trim();
}

const ALL = ["count", "viewport_top_k:20", "distinct_on", "group_min", "row_number:1", "row_number:2", "row_number:3", "row_number:5", "row_number:10",
  "lateral:1", "lateral:2", "lateral:3", "array_agg:1", "array_agg:3", "edge_pair:1",
  "count-fast", "distinct_on-fast", "row_number-fast:1", "row_number-fast:3", "row_number-fast:5", "edge_pair-fast:1",
  "distinct_on-fast@uuid", "distinct_on-fast@hashint8", "distinct_on-fast@tier"];
const variants = only && only !== "all" ? only.split(",") : ALL;
const VIEWS = ZOOMS.flatMap((zoom) => REGIONS.map((region) => ({ region, zoom })));
const docker = (args, input) => execFileSync("docker", ["exec", "-i", CONTAINER, ...args], { input, maxBuffer: 1 << 30, encoding: "utf8" });
const psql = (sql) => docker(["psql", "-U", "pickong", "-d", db, "-qAt", "-v", "ON_ERROR_STOP=1"], sql);
const pct = (v, p) => { const s = [...v].sort((a, b) => a - b); return Number(s[Math.min(s.length - 1, Math.ceil((p / 100) * s.length) - 1)].toFixed(1)); };
const safe = (v) => v.replace(/[^\w-]/g, "_");

if (mode === "verify") {
  // 같은 n · 같은 순위면 방식이 달라도 결과가 같아야 합니다. 두 번 실행해 결정성도 봅니다
  const groups = [["distinct_on", "group_min", "row_number:1", "lateral:1", "array_agg:1", "distinct_on-fast", "row_number-fast:1"],
    ["row_number:3", "lateral:3", "array_agg:3", "row_number-fast:3"], ["count", "count-fast"], ["edge_pair:1", "edge_pair-fast:1"]];
  const report = [];
  for (const group of groups) {
    const results = group.map((v) => psql("SET max_parallel_workers_per_gather = 0;" + VIEWS.map((w) => `SELECT md5(coalesce(string_agg(t::text, '|'), '')), count(*) FROM (${build(v, params(w.region, w.zoom))}) t;`).join("\n")));
    const again = psql("SET enable_hashagg = off; SET work_mem = '64kB';" + VIEWS.map((w) => `SELECT md5(coalesce(string_agg(t::text, '|'), '')), count(*) FROM (${build(group[0], params(w.region, w.zoom))}) t;`).join("\n"));
    group.forEach((v, i) => {
      const a = results[0].trim().split("\n"), b = results[i].trim().split("\n");
      report.push({ variant: v, views: b.length, differFromFirst: a.filter((x, k) => x !== b[k]).length });
    });
    report.push({ variant: group[0] + " (계획 · 메모리 바꿔 다시)", views: VIEWS.length, differFromFirst: results[0].trim().split("\n").filter((x, k) => x !== again.trim().split("\n")[k]).length });
  }
  writeFileSync(join(out, `verify-${db}.json`), JSON.stringify(report, null, 1));
  console.table(report);
}

if (mode === "bench") {
  const rows = [];
  for (const variant of variants) {
    const dir = `/tmp/bench-${process.pid}`;
    const files = VIEWS.map((w, i) => ({ name: `${dir}/${i}.sql`, sql: build(variant, params(w.region, w.zoom)) + ";\n" }));
    docker(["bash", "-c", `rm -rf ${dir} && mkdir -p ${dir} && cd ${dir} && bash -s`], files.map((f) => `cat > ${f.name} <<'EOF_SQL'\n${f.sql}EOF_SQL`).join("\n") + "\n");
    const args = files.flatMap((f) => ["-f", f.name]);
    const common = ["pgbench", "-U", "pickong", "-n", "-M", "simple", "-c", "1"];
    docker(["bash", "-c", `cd ${dir} && ${common.join(" ")} -t 60 ${args.join(" ")} ${db} > /dev/null`]);
    docker(["bash", "-c", `cd ${dir} && ${common.join(" ")} -t ${VIEWS.length * Number(repeats)} -l --log-prefix=lat --random-seed=1 ${args.join(" ")} ${db}` + " > /dev/null"]);
    // 첫 거래는 새 연결이 PostGIS를 처음 읽는 시간이 섞여 뺍니다
    const samples = docker(["bash", "-c", `cat ${dir}/lat.*`]).trim().split("\n").slice(1).map((l) => l.split(" ")).map((c) => ({ view: VIEWS[Number(c[3])], ms: Number(c[2]) / 1000 }));
    for (const zoom of [...ZOOMS, "all"]) {
      const ms = samples.filter((s) => zoom === "all" || s.view.zoom === zoom).map((s) => s.ms);
      rows.push({ db, variant, zoom, n: ms.length, p50: pct(ms, 50), p95: pct(ms, 95), p99: pct(ms, 99) });
    }
    console.log(variant.padEnd(28), rows.slice(-7).map((r) => `z${r.zoom} ${r.p50}/${r.p95}/${r.p99}`).join("  "));
    writeFileSync(join(out, `bench-${db}.json`), JSON.stringify(rows, null, 1));
  }
}

if (mode === "explain") {
  const rows = [];
  const views = [[1, 12], [1, 14], [1, 16], [1, 17], [7, 14]].map(([r, zoom]) => ({ region: REGIONS[r], zoom }));
  for (const variant of variants) {
    for (const w of views) {
      const sql = build(variant, params(w.region, w.zoom));
      psql(sql + ";");
      const text = psql(`EXPLAIN (ANALYZE, BUFFERS) ${sql};`);
      const json = JSON.parse(psql(`EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) ${sql};`))[0];
      writeFileSync(join(out, `${db}-${safe(variant)}-${w.region[0]}-z${w.zoom}.txt`), `${sql}\n\n${text}`);
      const nodes = [];
      (function walk(n) { nodes.push(n); (n.Plans ?? []).forEach(walk); })(json.Plan);
      const times = [1, 2, 3, 4].map(() => JSON.parse(psql(`EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) ${sql};`))[0]["Execution Time"]);
      const sorts = nodes.filter((n) => n["Node Type"].includes("Sort"));
      const total = (list, f) => list.reduce((a, n) => a + f(n), 0);
      const big = sorts.reduce((a, n) => (n["Actual Rows"] * n["Actual Loops"] >= (a?.["Actual Rows"] ?? 0) * (a?.["Actual Loops"] ?? 0) ? n : a), null);
      const child = big?.Plans?.[0];
      rows.push({
        variant, view: `${w.region[0]} z${w.zoom}`, execMs: Number(pct([json["Execution Time"], ...times], 50)), planMs: Number(json["Planning Time"].toFixed(1)),
        scans: [...new Set(nodes.filter((n) => n["Relation Name"] === "places").map((n) => `${n["Node Type"]}`))].join(" + "),
        gist: nodes.some((n) => n["Index Name"] === "ix_places_location_geom"), gistLoops: Math.max(0, ...nodes.filter((n) => n["Index Name"] === "ix_places_location_geom").map((n) => n["Actual Loops"])),
        rowsRead: Math.max(0, ...nodes.filter((n) => n["Index Name"] === "ix_places_location_geom" || n["Node Type"] === "Seq Scan" && n["Relation Name"] === "places").map((n) => n["Actual Rows"] * n["Actual Loops"])),
        rowsSorted: child ? child["Actual Rows"] * child["Actual Loops"] : 0, sortMethod: big?.["Sort Method"] ?? "-", sortKb: big?.["Sort Space Used"] ?? 0,
        disk: sorts.some((n) => n["Sort Space Type"] === "Disk") || nodes.some((n) => (n["Disk Usage"] ?? 0) > 0),
        temp: json.Plan["Temp Read Blocks"] + json.Plan["Temp Written Blocks"], hits: json.Plan["Shared Hit Blocks"], reads: json.Plan["Shared Read Blocks"], jit: Boolean(json.JIT), returned: json.Plan["Actual Rows"],
        workers: total(nodes, (n) => n["Workers Launched"] ?? 0),
      });
    }
  }
  writeFileSync(join(out, `explain-${db}.json`), JSON.stringify(rows, null, 1));
  console.table(rows.map(({ variant, view, execMs, planMs, scans, gistLoops, rowsRead, rowsSorted, sortMethod, sortKb, disk, hits, jit, returned, workers }) => ({ variant, view, execMs, planMs, scans, gistLoops, rowsRead, rowsSorted, sortMethod, sortKb, disk, hits, jit, returned, workers })));
}

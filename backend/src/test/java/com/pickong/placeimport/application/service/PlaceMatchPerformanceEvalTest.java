package com.pickong.placeimport.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.place.application.port.in.PlaceSearchUseCase;
import com.pickong.placeimport.application.dto.GeocodeResult;
import com.pickong.placeimport.application.service.MatchEvalDatabase.PlaceNames;
import com.pickong.placeimport.application.service.MatchEvalDatabase.Store;
import com.pickong.placeimport.domain.policy.BuildingAddress;
import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 링크 가져오기 장소 매칭의 속도 측정. LLM · 외부 API는 부르지 않고(좌표 변환은 바로 "못 찾음") 매칭만 잽니다.
 * <pre>
 * MATCH_EVAL=true MATCH_EVAL_LABEL=baseline ./gradlew test --tests '*PlaceMatchPerformanceEvalTest'
 * MATCH_EVAL_SCALES=100000,1000000   늘려서 다시 잴 장소 수 (기본: 원본만)
 * </pre>
 * 실행 계획은 auto_explain, 버퍼 · 실행 횟수는 pg_stat_statements에서 읽으므로 SQL이 바뀌어도 이 코드는 그대로 씁니다.
 */
@SpringBootTest
@Import(MatchEvalDatabase.Config.class)
@EnabledIfEnvironmentVariable(named = MatchEvalDatabase.ENABLED, matches = "true")
class PlaceMatchPerformanceEvalTest {

    /** P99를 볼 수 있는 최소 표본 */
    private static final int MIN_SAMPLES = 1_000;
    /** 느린 조건에서 한 항목에 쓰는 최대 시간. 이 안에 표본을 못 채우면 결과에 표본 수가 그대로 보입니다. */
    private static final long BUDGET_NANOS = 180_000_000_000L;
    private static final long HARD_BUDGET_NANOS = 60_000_000_000L;
    private static final String PLACE_QUERIES = "query ILIKE '%FROM places p%' AND query NOT ILIKE '%pg_stat%'";

    @Autowired
    PostgreSQLContainer container;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlaceSearchUseCase places;

    /** 느려지기 쉬운 이름. 기존 항목과 비교가 흔들리지 않게 따로 잽니다. */
    private Map<String, List<String>> hardNames;

    private final StringBuilder report = new StringBuilder("# 장소 매칭 속도\n\n");

    @Test
    @DisplayName("장소 검색 · 매칭 속도, 실행 계획, 버퍼")
    void measure() throws Exception {
        MatchEvalDatabase.load(container, jdbc);
        jdbc.execute("CREATE EXTENSION IF NOT EXISTS pg_stat_statements");
        List<Store> stores = MatchEvalDatabase.stores(jdbc);
        Map<String, List<String>> names = names(stores);
        List<ExtractedCandidate> inputs = inputs(stores);
        hardNames = hardNames(stores);

        measureAt(names, inputs);
        for (String scale : MatchEvalReport.env("MATCH_EVAL_SCALES", "").split(",")) {
            if (!scale.isBlank()) {
                grow(Integer.parseInt(scale.strip()));
                measureAt(names, inputs);
            }
        }
        MatchEvalReport.write("performance.md", report.toString());
    }

    private void measureAt(Map<String, List<String>> names, List<ExtractedCandidate> inputs) throws Exception {
        jdbc.execute("VACUUM (FULL, ANALYZE) places");
        jdbc.execute("CHECKPOINT");
        long rows = jdbc.queryForObject("SELECT count(*) FROM places", Long.class);
        report.append("# 장소 ").append(String.format("%,d", rows)).append("곳\n\n").append(MatchEvalReport.conditions(jdbc));
        sizes();

        for (int workers : new int[] {2, 0}) {
            setting("max_parallel_workers_per_gather", String.valueOf(workers));
            report.append(workers == 0 ? "## 병렬 끔\n\n" : "## 병렬 켬 (기본값 2, 운영과 같음)\n\n");
            singleSearch(names);
            buildingSearch(inputs);
            if (workers != 0) {
                matching(inputs);
                hardSearch();
            }
        }
        jdbc.execute("ALTER SYSTEM RESET max_parallel_workers_per_gather");
        jdbc.queryForObject("SELECT pg_reload_conf()", Boolean.class);
        plans(names, inputs);
        System.out.println(report);
    }

    private void sizes() {
        report.append("## 크기\n\n| 대상 | 크기 |\n|---|--:|\n");
        jdbc.query("""
                SELECT 'places 표(본문)' AS name, pg_size_pretty(pg_relation_size('places')) AS size, 0 AS ord
                UNION ALL
                SELECT indexrelid::regclass::text, pg_size_pretty(pg_relation_size(indexrelid)), 1
                  FROM pg_index WHERE indrelid = 'places'::regclass
                 ORDER BY ord, name
                """, rs -> {
            report.append("| ").append(rs.getString("name")).append(" | ").append(rs.getString("size")).append(" |\n");
        });
        report.append('\n');
    }

    /** 이름 하나 검색. 한 스레드에서 이름을 돌아가며 부르고, 첫 두 바퀴는 버립니다. */
    private void singleSearch(Map<String, List<String>> names) throws Exception {
        report.append("### 장소 하나 검색 (`PlaceSearchUseCase.searchByName`, 트랜잭션 포함)\n\n").append(TIME_HEADER);
        List<String> all = names.values().stream().flatMap(List::stream).toList();
        for (int warm = 0; warm < 2; warm++) {
            all.forEach(n -> places.searchByName(n, ImportCandidateMatcher.SEARCH_LIMIT));
        }
        Map<String, List<Long>> times = new LinkedHashMap<>();
        resetStats();
        long cpu = cpuMicros();
        long started = System.nanoTime();
        int done = 0;
        while (done < MIN_SAMPLES && System.nanoTime() - started < BUDGET_NANOS) {
            for (var group : names.entrySet()) {
                for (String name : group.getValue()) {
                    long from = System.nanoTime();
                    places.searchByName(name, ImportCandidateMatcher.SEARCH_LIMIT);
                    times.computeIfAbsent(group.getKey(), k -> new ArrayList<>()).add(System.nanoTime() - from);
                    done++;
                }
            }
        }
        cpu = cpuMicros() - cpu;
        times.forEach((group, t) -> report.append(timeRow(group, t)));
        report.append(timeRow("전체", times.values().stream().flatMap(List::stream).toList())).append('\n');
        queryStats("검색 " + done + "번", done, cpu);
    }

    /** 느려지기 쉬운 이름 검색. 종류마다 따로 재고 표 전체를 읽은 횟수도 봅니다. */
    private void hardSearch() throws Exception {
        report.append("### 느려지기 쉬운 이름 (`PlaceSearchUseCase.searchByName`)\n\n");
        for (var group : hardNames.entrySet()) {
            List<String> names = group.getValue();
            names.stream().limit(10).forEach(n -> places.searchByName(n, ImportCandidateMatcher.SEARCH_LIMIT));
            resetStats();
            long cpu = cpuMicros();
            List<Long> times = new ArrayList<>();
            long started = System.nanoTime();
            for (int i = 0; i < MIN_SAMPLES && System.nanoTime() - started < HARD_BUDGET_NANOS; i++) {
                long from = System.nanoTime();
                places.searchByName(names.get(i % names.size()), ImportCandidateMatcher.SEARCH_LIMIT);
                times.add(System.nanoTime() - from);
            }
            cpu = cpuMicros() - cpu;
            report.append(TIME_HEADER).append(timeRow(group.getKey(), times)).append('\n');
            queryStats("검색 " + times.size() + "번", times.size(), cpu);
        }
    }

    /** 같은 건물의 장소 찾기. 이름 검색과 따로 재서 매칭 시간에서 차지하는 몫을 봅니다. */
    private void buildingSearch(List<ExtractedCandidate> inputs) throws Exception {
        report.append("### 건물 하나 검색 (`PlaceSearchUseCase.searchByRoadAddress`, 트랜잭션 포함)\n\n").append(TIME_HEADER);
        List<String> addresses = inputs.stream().map(c -> BuildingAddress.parse(c.address()).orElseThrow().fullText().orElseThrow())
                .limit(MIN_SAMPLES).toList();
        addresses.stream().limit(50).forEach(a -> places.searchByRoadAddress(a, ImportCandidateMatcher.BUILDING_LIMIT));
        resetStats();
        long cpu = cpuMicros();
        long started = System.nanoTime();
        List<Long> times = new ArrayList<>();
        for (String address : addresses) {
            if (System.nanoTime() - started > BUDGET_NANOS) {
                break;
            }
            long from = System.nanoTime();
            places.searchByRoadAddress(address, ImportCandidateMatcher.BUILDING_LIMIT);
            times.add(System.nanoTime() - from);
        }
        cpu = cpuMicros() - cpu;
        report.append(timeRow("임의 장소의 건물", times)).append('\n');
        queryStats("검색 " + times.size() + "번", times.size(), cpu);
    }

    /** 링크 하나에서 장소 1 · 10 · 30곳이 나온 경우. 후보마다 다른 장소입니다. */
    private void matching(List<ExtractedCandidate> inputs) throws Exception {
        report.append("### 링크 하나의 매칭 단계 (`ImportCandidateMatcher.match`)\n\n").append(TIME_HEADER);
        StringBuilder queries = new StringBuilder("| 장소 수 | 장소 검색 SQL 실행 |\n|---|--:|\n");
        for (int size : new int[] {1, 10, 30}) {
            resetStats();
            List<Long> times = new ArrayList<>();
            long started = System.nanoTime();
            for (int i = 0; i < Math.max(100, 300 / size) && (i < 3 || System.nanoTime() - started < BUDGET_NANOS); i++) {
                long from = System.nanoTime();
                matcher().match(slice(inputs, i * size, size));
                times.add(System.nanoTime() - from);
            }
            report.append(timeRow("장소 " + size + "곳", times));
            Long calls = jdbc.queryForObject("SELECT coalesce(sum(calls), 0) FROM pg_stat_statements WHERE " + PLACE_QUERIES, Long.class);
            // 이름이 한 글자면 검색하지 않아(PlaceSearchService) 장소 수보다 조금 적습니다.
            queries.append("| %d | 링크당 평균 %.2f번 |%n".formatted(size, (double) calls / times.size()));
        }

        // 실행 스레드가 4개(ImportJobRequestedListener)라 링크 4개까지 동시에 매칭할 수 있습니다.
        List<Long> concurrent = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            for (int round = 0; round < 5; round++) {
                List<Future<Long>> futures = new ArrayList<>();
                for (int t = 0; t < 4; t++) {
                    int from = (round * 4 + t) * 30;
                    futures.add(pool.submit(() -> {
                        long start = System.nanoTime();
                        matcher().match(slice(inputs, from, 30));
                        return System.nanoTime() - start;
                    }));
                }
                for (Future<Long> future : futures) {
                    concurrent.add(future.get());
                }
            }
        }
        report.append(timeRow("장소 30곳 × 링크 4개 동시", concurrent)).append('\n').append(queries).append('\n');
    }

    private ImportCandidateMatcher matcher() {
        return new ImportCandidateMatcher(places, address -> GeocodeResult.of(GeocodeResult.Status.NOT_FOUND));
    }

    private long[] scansBefore;

    private void resetStats() {
        jdbc.queryForList("SELECT pg_stat_statements_reset()");
        scansBefore = scans();
    }

    /** places의 표 전체 읽기 · 인덱스 스캔 횟수. 병렬 작업자는 따로 세어 전체 읽기가 검색 수보다 많을 수 있습니다. */
    private long[] scans() {
        // 통계는 연결마다 모았다가 늦게 반영되므로 풀의 연결마다 바로 내보내게 합니다.
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                pool.submit(() -> jdbc.queryForList("SELECT pg_stat_force_next_flush(), pg_sleep(0.1)"));
            }
        }
        return jdbc.queryForObject("SELECT seq_scan, coalesce(idx_scan, 0) FROM pg_stat_user_tables WHERE relname = 'places'",
                (rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)});
    }

    private void queryStats(String title, int searches, long cpuMicros) {
        Map<String, Object> s = jdbc.queryForMap("""
                SELECT sum(calls) AS calls, sum(rows) / sum(calls) AS rows, sum(total_exec_time) / sum(calls) AS ms,
                       sum(shared_blks_hit) / sum(calls) AS hit, sum(shared_blks_read) / sum(calls) AS read
                  FROM pg_stat_statements WHERE %s
                """.formatted(PLACE_QUERIES));
        long[] scans = scans();
        report.append("| ").append(title).append(" | 값 |\n|---|--:|\n")
                .append("| 검색 한 번당 장소 SQL | %.2f번 |%n".formatted(num(s, "calls") / searches))
                .append("| SQL 한 번의 DB 실행 시간(평균) | %.2fms |%n".formatted(num(s, "ms")))
                .append("| 돌려준 행 | %.1f |%n".formatted(num(s, "rows")))
                .append("| 공유 버퍼 hit / read (8KB 블록) | %.0f / %.0f |%n".formatted(num(s, "hit"), num(s, "read")))
                .append("| places 표 전체 읽기 / 인덱스 스캔 | %d / %d |%n".formatted(scans[0] - scansBefore[0], scans[1] - scansBefore[1]))
                .append("| 검색 한 번당 DB 컨테이너 CPU 시간 | %.1fms |%n%n".formatted(cpuMicros / 1000.0 / searches));
    }

    private static double num(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).doubleValue();
    }

    private long cpuMicros() throws Exception {
        String stat = container.execInContainer("cat", "/sys/fs/cgroup/cpu.stat").getStdout();
        return Long.parseLong(stat.lines().filter(l -> l.startsWith("usage_usec")).findFirst().orElseThrow().split(" ")[1]);
    }

    /** 앱이 보낸 SQL 그대로의 실행 계획을 서버 로그(auto_explain)에서 가져옵니다. */
    private void plans(Map<String, List<String>> names, List<ExtractedCandidate> inputs) throws Exception {
        setting("auto_explain.log_analyze", "on");
        setting("auto_explain.log_buffers", "on");
        report.append("## 실행 계획 (EXPLAIN ANALYZE, BUFFERS)\n\n");
        Map<String, List<String>> all = new LinkedHashMap<>(names);
        all.putAll(hardNames);
        for (var group : all.entrySet()) {
            String name = group.getValue().get(0);
            plan(group.getKey() + ": " + name, () -> places.searchByName(name, ImportCandidateMatcher.SEARCH_LIMIT));
        }
        String address = BuildingAddress.parse(inputs.get(0).address()).orElseThrow().fullText().orElseThrow();
        plan("건물: " + address, () -> places.searchByRoadAddress(address, ImportCandidateMatcher.BUILDING_LIMIT));
    }

    private void plan(String title, Runnable search) throws Exception {
        search.run();
        setting("auto_explain.log_min_duration", "0");
        String marker = "match-eval-" + System.nanoTime();
        jdbc.queryForObject("SELECT '" + marker + "'", String.class);
        search.run();
        Thread.sleep(500);
        setting("auto_explain.log_min_duration", "-1");
        Thread.sleep(300);
        String logs = container.getLogs();
        String mine = logs.substring(logs.indexOf(marker));
        int query = mine.indexOf("FROM places p");
        assertThat(query).as("장소 검색 실행 계획").isPositive();
        int planStart = mine.indexOf("\tLimit", query);
        StringBuilder plan = new StringBuilder();
        for (String line : mine.substring(planStart).split("\n")) {
            if (!line.startsWith("\t")) {
                break;
            }
            plan.append(line.strip().length() > 220 ? line.substring(1, 220) + " …" : line.substring(1)).append('\n');
        }
        report.append("**").append(title).append("**\n\n```\n").append(plan).append("```\n\n");
    }

    private void setting(String name, String value) throws InterruptedException {
        jdbc.execute("ALTER SYSTEM SET " + name + " = '" + value + "'");
        jdbc.queryForObject("SELECT pg_reload_conf()", Boolean.class);
        Thread.sleep(200);
    }

    /**
     * 원본 분포를 유지하며 장소를 늘립니다. 상호가 5곳 이상인 이름(체인)은 그대로 두어 전국처럼 지점이 함께 늘고,
     * 나머지는 글자를 바꿔 새 이름으로 만듭니다. 시군구는 원본의 묶음을 유지한 채 다른 시군구로 바꿔 지역 밀집도도 유지합니다.
     * 속도 비교용 데이터라 정확도 측정에는 쓰지 않습니다.
     */
    private void grow(int target) {
        jdbc.execute("CREATE TABLE IF NOT EXISTS eval_base AS SELECT * FROM places");
        long base = jdbc.queryForObject("SELECT count(*) FROM eval_base", Long.class);
        for (int copy = 1; ; copy++) {
            long now = jdbc.queryForObject("SELECT count(*) FROM places", Long.class);
            if (now >= target) {
                return;
            }
            if (now >= base * (copy + 1)) {
                continue;
            }
            jdbc.update("""
                    WITH chain AS (
                        SELECT split_part(name, ' ', 1) AS brand FROM eval_base GROUP BY 1 HAVING count(*) >= 5
                    ), regions AS (
                        SELECT name, row_number() OVER (ORDER BY code) - 1 AS n, count(*) OVER () AS total FROM region_boundaries
                    ), base_regions AS (
                        SELECT region, row_number() OVER (ORDER BY region) - 1 AS n FROM (SELECT DISTINCT region FROM eval_base) r
                    )
                    INSERT INTO places (name, address, location, region, category, source_type, visibility, description)
                    SELECT CASE WHEN c.brand IS NOT NULL THEN b.name
                                ELSE translate(b.name, '가나다라마바사아자차카타파하고노도로모보소오조초이기지리시미',
                                               substr(repeat('나다라마바사아자차카타파하가노도로모보소오조초고기지리시미이', 2), ?, 30)) END,
                           regexp_replace(b.address, '^\\S+ \\S+', r.name), b.location, r.name,
                           b.category, b.source_type, b.visibility, b.description
                      FROM eval_base b
                      JOIN base_regions br ON br.region = b.region
                      JOIN regions r ON r.n = (br.n + ? * 37) % r.total
                      LEFT JOIN chain c ON c.brand = split_part(b.name, ' ', 1)
                     ORDER BY b.id
                     LIMIT ?
                    """, copy, copy, target - now);
        }
    }

    private Map<String, List<String>> names(List<Store> stores) {
        Map<String, List<String>> names = new LinkedHashMap<>();
        names.put("브랜드명", MatchEvalCases.BRANDS);
        names.put("임의 장소의 전체 이름", MatchEvalCases.sample(stores, 40, 20).stream().map(Store::name).toList());
        names.put("두 글자 이름", MatchEvalCases.sample(stores.stream()
                .filter(s -> PlaceNames.compact(s.name()).length() == 2).toList(), 15, 21).stream().map(Store::name).toList());
        names.put("DB에 없는 이름", MatchEvalCases.sample(stores, 15, 22).stream().map(s -> s.name() + "뷁뷁").toList());
        return names;
    }

    private static Map<String, List<String>> hardNames(List<Store> stores) {
        List<String> longest = stores.stream().map(Store::name).distinct()
                .sorted(java.util.Comparator.comparingInt((String n) -> -PlaceNames.compact(n).length()).thenComparing(n -> n))
                .limit(50).toList();
        String text = String.join("", MatchEvalCases.sample(stores, 60, 24).stream().map(s -> PlaceNames.compact(s.name())).toList());
        Map<String, List<String>> names = new LinkedHashMap<>();
        names.put("DB에서 가장 긴 이름 50개", longest);
        names.put("50자 이름", java.util.stream.IntStream.range(0, 50).mapToObj(i -> text.substring(i, i + 50)).toList());
        names.put("51자 이름", java.util.stream.IntStream.range(0, 50).mapToObj(i -> text.substring(i, i + 51)).toList());
        names.put("200자 이름", java.util.stream.IntStream.range(0, 50).mapToObj(i -> text.substring(i, i + 200)).toList());
        names.put("부호가 이어진 이름", stores.stream().map(Store::name).distinct()
                .filter(n -> PlaceNames.compact(n).matches(".*[^\\p{L}\\p{N}]{2}.*")).sorted().toList());
        names.put("영문 · 숫자 두 글자", List.of("CU", "GS", "25", "KT", "SK", "BK"));
        return names;
    }

    private static List<ExtractedCandidate> inputs(List<Store> stores) {
        return MatchEvalCases.sample(stores, 3_000, 23).stream()
                .map(s -> new ExtractedCandidate(s.name(), MatchEvalCases.promptAddress(s), null, null)).toList();
    }

    private static List<ExtractedCandidate> slice(List<ExtractedCandidate> inputs, int from, int size) {
        int start = from % (inputs.size() - size);
        return inputs.subList(start, start + size);
    }

    private static final String TIME_HEADER = "| 대상 | 표본 | 평균 | P50 | P95 | P99 | 최대 |\n|---|--:|--:|--:|--:|--:|--:|\n";

    private static String timeRow(String name, List<Long> nanos) {
        long[] sorted = nanos.stream().mapToLong(Long::longValue).sorted().toArray();
        return String.format(Locale.ROOT, "| %s | %d | %.1fms | %.1fms | %.1fms | %s | %.1fms |%n", name, sorted.length,
                Arrays.stream(sorted).average().orElse(0) / 1e6, percentile(sorted, 50), percentile(sorted, 95),
                sorted.length < 100 ? "표본 부족" : String.format(Locale.ROOT, "%.1fms", percentile(sorted, 99)),
                sorted[sorted.length - 1] / 1e6);
    }

    private static double percentile(long[] sorted, int p) {
        return sorted[Math.max(0, (int) Math.ceil(p / 100.0 * sorted.length) - 1)] / 1e6;
    }
}

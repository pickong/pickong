package com.pickong.placeimport.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.common.domain.GeoPoint;
import com.pickong.place.application.dto.PlaceSearchItem;
import com.pickong.place.application.port.in.PlaceSearchUseCase;
import com.pickong.placeimport.application.dto.GeocodeResult;
import com.pickong.placeimport.application.dto.ImportCandidate;
import com.pickong.placeimport.application.dto.ImportPlace;
import com.pickong.placeimport.application.service.MatchEvalCases.Case;
import com.pickong.placeimport.application.service.MatchEvalCases.Split;
import com.pickong.placeimport.application.service.MatchEvalDatabase.Store;
import com.pickong.placeimport.application.service.MatchEvalMetrics.Outcome;
import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 링크 가져오기 장소 매칭의 정확도 측정. 실제 {@link ImportCandidateMatcher}와 장소 검색 빈을 상가 5.6만 곳이 든
 * PostgreSQL에서 돌립니다. 통과 · 실패를 가르는 테스트가 아니라 개선 전후를 같은 입력으로 비교하는 도구라 평소에는 건너뜁니다.
 * <pre>
 * MATCH_EVAL=true MATCH_EVAL_LABEL=baseline ./gradlew test --tests '*PlaceMatchAccuracyEvalTest'
 * </pre>
 * <ul>
 *   <li>MATCH_EVAL_SAMPLE: 상황마다 뽑는 장소 수 (기본 1000)</li>
 *   <li>MATCH_EVAL_HOLDOUT=true: 검증용 세트도 함께 출력. 규칙을 조정하는 동안에는 켜지 않습니다</li>
 *   <li>MATCH_EVAL_BLOG_CSV: 사람이 정답을 단 블로그 세트. 열: 글번호,이름,주소,동네,정답 상가업소번호(DB에 없으면 NONE)</li>
 * </ul>
 */
@SpringBootTest
@Import(MatchEvalDatabase.Config.class)
@EnabledIfEnvironmentVariable(named = MatchEvalDatabase.ENABLED, matches = "true")
class PlaceMatchAccuracyEvalTest {

    private static final int THREADS = 8;

    @Autowired
    PostgreSQLContainer container;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlaceSearchUseCase places;

    @Autowired
    PlatformTransactionManager transactions;

    private List<Store> stores;
    private Map<String, List<Store>> sameStore;
    private Map<String, String> bizIds;
    /** 도로명주소 · 지번주소 → 그 주소의 도로명주소들 */
    private Map<String, Set<String>> roadsByAddress;

    @BeforeEach
    void load() throws Exception {
        MatchEvalDatabase.load(container, jdbc);
        jdbc.execute("VACUUM ANALYZE places");
        stores = MatchEvalDatabase.stores(jdbc);
        sameStore = stores.stream().collect(Collectors.groupingBy(Store::identity));
        bizIds = stores.stream().collect(Collectors.toMap(Store::publicId, Store::bizId));
        roadsByAddress = new HashMap<>();
        for (Store s : stores) {
            for (String address : List.of(s.address(), s.lotAddress())) {
                roadsByAddress.computeIfAbsent(MatchEvalCases.shortSido(address), k -> new HashSet<>()).add(s.address());
            }
        }
    }

    @Test
    @DisplayName("상황별 정확도: 정답이 DB에 있을 때와 없을 때")
    void synthetic() throws Exception {
        int sample = Integer.parseInt(MatchEvalReport.env("MATCH_EVAL_SAMPLE", "1000"));
        List<Case> cases = MatchEvalCases.create(stores, sample);
        List<Result> results = evaluate(cases);
        assertThat(results).hasSameSizeAs(cases);

        StringBuilder report = new StringBuilder("# 장소 매칭 정확도 (합성 입력)\n\n").append(MatchEvalReport.conditions(jdbc))
                .append("상황마다 장소 %d곳 표본(브랜드는 전수), 난수 고정. 정답 확정률 · Recall · Top은 정답이 DB에 있는 입력이 분모입니다.%n%n"
                        .formatted(sample));
        section(report, "조정용 세트", results.stream().filter(r -> r.testCase().split() == Split.TUNE).toList());
        if (Boolean.parseBoolean(MatchEvalReport.env("MATCH_EVAL_HOLDOUT", "false"))) {
            section(report, "검증용 세트", results.stream().filter(r -> r.testCase().split() == Split.HOLDOUT).toList());
            section(report, "전체", results);
        }
        MatchEvalReport.write("accuracy.md", report.toString());
        MatchEvalReport.write("accuracy-cases.csv", csv(results));
    }

    @Test
    @DisplayName("추가 상황 정확도: 지번, 다른 체인, 법인명 · 지점명 표기 차이 (기존 합계와 섞지 않음)")
    void extra() throws Exception {
        List<Result> results = evaluate(MatchEvalCases.extra(stores, Integer.parseInt(MatchEvalReport.env("MATCH_EVAL_SAMPLE", "1000"))));
        StringBuilder report = new StringBuilder("# 장소 매칭 정확도 (추가 상황)\n\n").append(MatchEvalReport.conditions(jdbc));
        section(report, "전체", results);
        MatchEvalReport.write("accuracy-extra.md", report.toString());
        MatchEvalReport.write("accuracy-extra-cases.csv", csv(results));
    }

    @Test
    @DisplayName("블로그 세트 정확도")
    @EnabledIfEnvironmentVariable(named = "MATCH_EVAL_BLOG_CSV", matches = ".+")
    void blog() throws Exception {
        Map<String, Store> byBizId = stores.stream().collect(Collectors.toMap(Store::bizId, s -> s));
        List<Case> cases = new ArrayList<>();
        List<String> lines = Files.readAllLines(Path.of(System.getenv("MATCH_EVAL_BLOG_CSV")), StandardCharsets.UTF_8);
        for (String line : lines.subList(1, lines.size())) {
            String[] row = MatchEvalDatabase.csvRow(line);
            Store answer = row[4].strip().equals("NONE") ? null : byBizId.get(row[4].strip());
            if (answer == null && !row[4].strip().equals("NONE")) {
                throw new IllegalArgumentException("DB에 없는 상가업소번호: " + line);
            }
            cases.add(new Case("블로그", MatchEvalCases.split(row[0]), answer != null,
                    new ExtractedCandidate(row[1], row[2], row[3], null), answer));
        }
        List<Result> results = evaluate(cases);
        StringBuilder report = new StringBuilder("# 장소 매칭 정확도 (블로그)\n\n").append(MatchEvalReport.conditions(jdbc));
        section(report, "전체", results);
        MatchEvalReport.write("accuracy-blog.md", report.toString());
        MatchEvalReport.write("accuracy-blog-cases.csv", csv(results));
    }

    /** @param searches 장소 검색을 부를 때마다 돌려받은 장소(순서 그대로) */
    private record Result(Case testCase, Outcome outcome, ImportCandidate matched, List<List<String>> searches) {
    }

    private List<Result> evaluate(List<Case> cases) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<Result>> futures = cases.stream().map(c -> pool.submit(() -> evaluate(c))).toList();
            List<Result> results = new ArrayList<>(cases.size());
            for (Future<Result> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    /** 정답이 DB에 없는 입력은 그 장소만 지운 상태로 매칭하고 되돌립니다. 다른 입력에는 보이지 않습니다. */
    private Result evaluate(Case c) {
        if (c.answerInDb() || c.answer() == null) {
            return match(c);
        }
        return new TransactionTemplate(transactions).execute(status -> {
            status.setRollbackOnly();
            for (Store same : sameStore.get(c.answer().identity())) {
                jdbc.update("UPDATE places SET deleted_at = now() WHERE id = ?", same.id());
            }
            return match(c);
        });
    }

    private Result match(Case c) {
        List<String> found = new ArrayList<>();
        List<List<String>> searches = new ArrayList<>();
        int[] geocodes = {0};
        ImportCandidate result = new ImportCandidateMatcher(recording(found, searches), address -> {
            geocodes[0]++;
            return geocode(address);
        }).match(List.of(c.input())).get(0);

        List<String> answers = c.answerInDb()
                ? sameStore.get(c.answer().identity()).stream().map(Store::publicId).toList() : List.of();
        List<String> suggested = Stream.concat(Stream.ofNullable(result.matchedPlace()), result.alternatives().stream())
                .map(ImportPlace::id).toList();
        boolean confirmed = !result.needsReview();
        return new Result(c, new Outcome(c.answerInDb(), confirmed,
                confirmed && answers.contains(result.matchedPlace().id()),
                found.size(), rank(found, answers), rank(suggested, answers), geocodes[0]), result, searches);
    }

    /** 메서드가 늘거나 바뀌어도 쓸 수 있게, 장소 검색이 돌려준 장소를 부른 순서대로(중복 없이) 기록합니다. */
    private PlaceSearchUseCase recording(List<String> found, List<List<String>> searches) {
        return (PlaceSearchUseCase) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {PlaceSearchUseCase.class}, (proxy, method, args) -> {
                    Object result;
                    try {
                        result = method.invoke(places, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (result instanceof List<?> list) {
                        List<String> ids = list.stream().map(item -> ((PlaceSearchItem) item).publicId().toString()).toList();
                        searches.add(ids);
                        ids.stream().filter(id -> !found.contains(id)).forEach(found::add);
                    }
                    return result;
                });
    }

    /**
     * 외부 API 대신 상가 데이터로 답합니다. 실제 API처럼 주소가 정확히 같은 건물이 하나일 때만 찾고, 지번 하나에 도로명주소가
     * 여럿이면 고르지 않습니다. 상가가 없는 건물은 알 수 없어 실제보다 "여러 곳"이 적게 나올 수 있습니다.
     */
    private GeocodeResult geocode(String address) {
        Set<String> roads = roadsByAddress.getOrDefault(MatchEvalCases.shortSido(address), Set.of());
        return switch (roads.size()) {
            case 0 -> GeocodeResult.of(GeocodeResult.Status.NOT_FOUND);
            case 1 -> GeocodeResult.found(new GeoPoint(37.5, 127.0), roads.iterator().next());
            default -> GeocodeResult.of(GeocodeResult.Status.AMBIGUOUS);
        };
    }

    private static int rank(List<String> ids, List<String> answers) {
        for (int i = 0; i < ids.size(); i++) {
            if (answers.contains(ids.get(i))) {
                return i + 1;
            }
        }
        return 0;
    }

    private static void section(StringBuilder report, String title, List<Result> results) {
        report.append("## ").append(title).append("\n\n");
        for (boolean inDb : new boolean[] {true, false}) {
            report.append(inDb ? "### 정답이 DB에 있음\n\n" : "### 정답이 DB에 없음 (모두 확인 필요여야 함)\n\n")
                    .append(MatchEvalMetrics.HEADER);
            Map<String, List<Outcome>> byScenario = results.stream().filter(r -> r.testCase().answerInDb() == inDb)
                    .collect(Collectors.groupingBy(r -> r.testCase().scenario(), LinkedHashMap::new,
                            Collectors.mapping(Result::outcome, Collectors.toList())));
            byScenario.forEach((name, outcomes) -> report.append(MatchEvalMetrics.of(outcomes).row(name)));
            report.append(MatchEvalMetrics.of(byScenario.values().stream().flatMap(List::stream).toList()).row("합계"));
            report.append('\n');
        }
        report.append("### 있음 + 없음\n\n").append(MatchEvalMetrics.HEADER)
                .append(MatchEvalMetrics.of(results.stream().map(Result::outcome).toList()).row("합계")).append('\n');
    }

    /** 단계끼리 장소와 순서까지 비교할 수 있게, 실행마다 바뀌는 공개 id 대신 상가업소번호로 적습니다. */
    private String csv(List<Result> results) {
        StringBuilder csv = new StringBuilder("scenario,split,answer_in_db,input_name,input_address,input_region,answer_id,"
                + "answer_name,answer_address,outcome,matched_name,matched_address,confidence,candidates,search_rank,suggest_rank,geocodes,"
                + "matched_id,suggested_ids,searched_ids\n");
        for (Result r : results) {
            Case c = r.testCase();
            Outcome o = r.outcome();
            ImportPlace matched = r.matched().matchedPlace();
            csv.append(Stream.of(c.scenario(), c.split(), c.answerInDb(), c.input().name(), c.input().address(), c.input().region(),
                            c.answer() == null ? null : c.answer().bizId(), c.answer() == null ? null : c.answer().name(),
                            c.answer() == null ? null : c.answer().address(),
                            !o.confirmed() ? "REVIEW" : o.correct() ? "CORRECT" : "WRONG",
                            matched == null ? null : matched.name(), matched == null ? null : matched.address(),
                            r.matched().confidence(), o.candidates(), o.searchRank(), o.suggestRank(), o.geocodes(),
                            matched == null ? null : bizIds.get(matched.id()),
                            r.matched().alternatives().stream().map(a -> bizIds.get(a.id())).collect(Collectors.joining(" ")),
                            r.searches().stream().map(ids -> ids.stream().map(bizIds::get).collect(Collectors.joining(" ")))
                                    .collect(Collectors.joining(" | ")))
                    .map(PlaceMatchAccuracyEvalTest::cell).collect(Collectors.joining(","))).append('\n');
        }
        return csv.toString();
    }

    private static String cell(Object value) {
        return value == null ? "" : '"' + value.toString().replace("\"", "\"\"") + '"';
    }
}

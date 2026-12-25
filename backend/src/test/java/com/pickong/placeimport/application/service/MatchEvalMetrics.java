package com.pickong.placeimport.application.service;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * 매칭 정확도 지표. 분모: 전체(total) = 정답이 DB에 있는 입력(answerable) + 없는 입력(absent).
 * 후보 재현율은 검색이 돌려준 후보 안에 정답이 있는 비율입니다(후보가 20곳 이하면 Recall@20과 같음).
 * 정답이 DB에 없는 입력은 "확인 필요"가 올바른 결과이고, 무엇이든 자동 확정하면 오확정입니다.
 */
record MatchEvalMetrics(int total, int answerable, int absent, int correct, int wrongAnswerable, int wrongAbsent,
                        int review, int noCandidate, int recall, int top1, int top3, int geocodes) {

    /**
     * 입력 하나의 결과.
     *
     * @param confirmed    자동 확정했는지
     * @param correct      확정한 장소가 정답인지
     * @param searchRank   검색이 돌려준 후보 중 정답의 순서(1부터). 없으면 0
     * @param suggestRank  확정된 장소 + 비슷한 장소 순서에서 정답의 순서(1부터). 없으면 0
     */
    record Outcome(boolean answerInDb, boolean confirmed, boolean correct, int candidates, int searchRank,
                   int suggestRank, int geocodes) {
    }

    static MatchEvalMetrics of(Collection<Outcome> outcomes) {
        List<Outcome> in = outcomes.stream().filter(Outcome::answerInDb).toList();
        List<Outcome> out = outcomes.stream().filter(o -> !o.answerInDb()).toList();
        return new MatchEvalMetrics(outcomes.size(), in.size(), out.size(),
                count(in, o -> o.confirmed() && o.correct()),
                count(in, o -> o.confirmed() && !o.correct()),
                count(out, Outcome::confirmed),
                count(outcomes, o -> !o.confirmed()),
                count(outcomes, o -> o.candidates() == 0),
                count(in, o -> o.searchRank() >= 1),
                count(in, o -> o.suggestRank() == 1),
                count(in, o -> o.suggestRank() >= 1 && o.suggestRank() <= 3),
                outcomes.stream().mapToInt(Outcome::geocodes).sum());
    }

    int wrong() {
        return wrongAnswerable + wrongAbsent;
    }

    int confirmed() {
        return correct + wrong();
    }

    static final String HEADER = """
            | 상황 | N | 정답 확정 | 오확정 | 확인 필요 | 정답 확정률 | **오확정률** | 확정 중 오답 | 자동 확정률 | 후보 재현율 | Top-1 | Top-3 | 후보 0건 | 지오코딩 |
            |---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
            """;

    String row(String name) {
        return "| %s | %d | %d | %d | %d | %s | **%s** | %s | %s | %s | %s | %s | %s | %d |%n".formatted(
                name, total, correct, wrong(), review,
                percent(correct, answerable), percent(wrong(), total), percent(wrong(), confirmed()),
                percent(confirmed(), total), percent(recall, answerable), percent(top1, answerable),
                percent(top3, answerable), percent(noCandidate, total), geocodes);
    }

    static String percent(int count, int of) {
        return of == 0 ? "-" : String.format(Locale.ROOT, "%.1f%%", 100.0 * count / of);
    }

    private static int count(Collection<Outcome> outcomes, java.util.function.Predicate<Outcome> condition) {
        return (int) outcomes.stream().filter(condition).count();
    }
}

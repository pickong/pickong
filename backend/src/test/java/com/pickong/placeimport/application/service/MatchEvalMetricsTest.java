package com.pickong.placeimport.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.placeimport.application.service.MatchEvalMetrics.Outcome;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 측정 도구가 틀리면 개선 전후 비교가 모두 틀리므로 지표의 분모를 확인합니다. */
class MatchEvalMetricsTest {

    @Test
    @DisplayName("정답이 DB에 있는 입력과 없는 입력의 분모를 나눔")
    void denominators() {
        MatchEvalMetrics m = MatchEvalMetrics.of(List.of(
                new Outcome(true, true, true, 20, 1, 1, 0),
                new Outcome(true, true, false, 20, 0, 0, 0),
                new Outcome(true, false, false, 20, 20, 3, 1),
                new Outcome(true, false, false, 30, 21, 0, 1),
                new Outcome(false, true, false, 5, 0, 0, 0),
                new Outcome(false, false, false, 0, 0, 0, 1)));

        assertThat(m.total()).isEqualTo(6);
        assertThat(m.answerable()).isEqualTo(4);
        assertThat(m.absent()).isEqualTo(2);
        assertThat(m.correct()).isEqualTo(1);
        assertThat(m.wrongAnswerable()).isEqualTo(1);
        assertThat(m.wrongAbsent()).isEqualTo(1);
        assertThat(m.confirmed() + m.review()).isEqualTo(m.total());
        assertThat(m.recall20()).isEqualTo(2);
        assertThat(m.top1()).isEqualTo(1);
        assertThat(m.top3()).isEqualTo(2);
        assertThat(m.noCandidate()).isEqualTo(1);
        assertThat(m.geocodes()).isEqualTo(3);
        // 정답 확정률 1/4, 오확정률 2/6, 확정 중 오답 2/3, 자동 확정률 3/6
        assertThat(m.row("x")).contains("| 25.0% | **33.3%** | 66.7% | 50.0% |");
    }

    @Test
    @DisplayName("분모가 0이면 -")
    void emptyDenominator() {
        MatchEvalMetrics m = MatchEvalMetrics.of(List.of(new Outcome(false, false, false, 0, 0, 0, 0)));

        assertThat(m.row("x")).contains("| - | **0.0%** | - | 0.0% | - |");
    }
}

package com.pickong.common.throttle;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CallSpacerTest {

    private static final Duration INTERVAL = Duration.ofMillis(200);

    @Test
    @DisplayName("같은 키는 두 번째 호출부터 간격만큼 기다리고, 다른 키는 기다리지 않음")
    void spacesSameKeyOnly() throws InterruptedException {
        CallSpacer spacer = new CallSpacer();

        long start = System.nanoTime();
        spacer.await("a", INTERVAL);
        spacer.await("b", INTERVAL);
        assertThat(elapsedMillis(start)).isLessThan(150);

        spacer.await("a", INTERVAL);
        assertThat(elapsedMillis(start)).isGreaterThanOrEqualTo(190);
    }

    @Test
    @DisplayName("간격이 이미 지났으면 기다리지 않음")
    void noWaitAfterInterval() throws InterruptedException {
        CallSpacer spacer = new CallSpacer();
        spacer.await("a", Duration.ofMillis(10));
        Thread.sleep(60);

        long start = System.nanoTime();
        spacer.await("a", Duration.ofMillis(10));
        assertThat(elapsedMillis(start)).isLessThan(40);
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}

package com.pickong.common.throttle;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/**
 * 같은 키를 쓰는 호출 사이에 최소 간격을 둡니다. 모듈이 달라도 키가 같으면 한 줄로 기다립니다.
 *
 * <p>외부 API의 호출 한도가 승인키마다 걸리면, 그 키를 쓰는 모든 호출이 이 간격을 함께 지켜야 합니다.
 * 키에 승인키 값을 넣는 경우가 있으므로 키를 로그에 남기지 않습니다. 한 서버 프로세스 안에서만 지킵니다.
 */
@Component
public class CallSpacer {

    private final ConcurrentMap<String, Slot> slots = new ConcurrentHashMap<>();

    /**
     * 이 키로 마지막에 부른 뒤 {@code interval}이 지날 때까지 기다리고, 지금을 마지막 호출로 적습니다.
     *
     * @throws InterruptedException 기다리는 중 중단됨 (중단 표시는 호출한 쪽이 다시 세움)
     */
    public void await(String key, Duration interval) throws InterruptedException {
        slots.computeIfAbsent(key, k -> new Slot()).await(interval.toNanos());
    }

    private static final class Slot {

        private long lastCallNanos;
        private boolean called;

        synchronized void await(long intervalNanos) throws InterruptedException {
            if (called) {
                long wait = lastCallNanos + intervalNanos - System.nanoTime();
                if (wait > 0) {
                    Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
                }
            }
            lastCallNanos = System.nanoTime();
            called = true;
        }
    }
}

package com.ecommerce.platform.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

class RedisGuardTest {

    private final AtomicLong now = new AtomicLong(Long.MAX_VALUE - 1_000);
    private final RedisGuard guard = new RedisGuard(now::get);
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    void skipsRedisAfterAFailureAndTriesAgainAfterThePause() {
        assertThat(guard.call(this::down)).isEmpty();
        assertThat(guard.call(this::up)).isEmpty();
        assertThat(calls).hasValue(1);

        now.addAndGet(RedisGuard.PAUSE.toNanos());
        assertThat(guard.call(this::up)).contains("ok");
        assertThat(guard.run(() -> { })).isTrue();
        assertThat(guard.available()).isTrue();
    }

    @Test
    void onlyOneCallProbesAfterThePause() {
        guard.call(this::down);
        now.addAndGet(RedisGuard.PAUSE.toNanos());
        assertThat(guard.available()).isTrue();
        assertThat(guard.available()).isFalse();
    }

    @Test
    void aFailedRetryStartsAnotherPause() {
        guard.call(this::down);
        now.addAndGet(RedisGuard.PAUSE.toNanos());
        guard.call(this::down);
        assertThat(guard.available()).isFalse();
        assertThat(calls).hasValue(2);
    }

    @Test
    void doesNotHideProgrammingErrors() {
        assertThatThrownBy(() -> guard.call(() -> {
            throw new IllegalStateException("bug");
        })).hasMessage("bug");
        assertThat(guard.available()).isTrue();
    }

    private String up() {
        calls.incrementAndGet();
        return "ok";
    }

    private String down() {
        calls.incrementAndGet();
        throw new RedisConnectionFailureException("down");
    }
}

package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ServiceHealthTest {

    private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");

    private final AtomicLong nanos = new AtomicLong();
    private final ServiceHealth health = new ServiceHealth(
            nanos::get, Duration.ofMillis(500), Duration.ofSeconds(1));

    @Test
    void unknownUntilAnAnswerOrThreeFailures() {
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.UNKNOWN);
        assertThat(health.checkedAt()).isNull();

        probe(false, 10);
        probe(false, 10);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.UNKNOWN);

        probe(false, 10);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.DOWN);
        assertThat(health.checkedAt()).isEqualTo(NOW);
    }

    @Test
    void oneOrTwoFailuresKeepTheLastStatusAndASuccessClearsTheCount() {
        probe(true, 10);
        probe(false, 10);
        probe(false, 10);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.UP);
        probe(true, 10);
        probe(false, 10);
        probe(false, 10);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.UP);
    }

    @Test
    void slowProbe() {
        probe(true, 500);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.UP);
        probe(true, 501);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.SLOW);
    }

    @Test
    void slowTrafficMakesItSlowForFiveMinutes() {
        for (int i = 0; i < 20; i++) {
            health.record(Duration.ofMillis(i < 18 ? 100 : 1500), false);
        }
        probe(true, 10);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.SLOW);
        assertThat(health.traffic().p95Ms()).isEqualTo(1500);
        assertThat(health.traffic().requests()).isEqualTo(20);

        nanos.addAndGet(Duration.ofMinutes(5).plusSeconds(1).toNanos());
        probe(true, 10);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.UP);
        assertThat(health.traffic().requests()).isZero();
        assertThat(health.traffic().p95Ms()).isNull();
    }

    @Test
    void aFewSlowRequestsAreNotEnoughToCallItSlow() {
        for (int i = 0; i < 19; i++) {
            health.record(Duration.ofMillis(1500), false);
        }
        probe(true, 10);
        assertThat(health.status()).isEqualTo(ServiceHealth.Status.UP);
    }

    @Test
    void errorRateIsTheShareOfFailedRequests() {
        health.record(Duration.ofMillis(5), true);
        health.record(Duration.ofMillis(5), false);
        health.record(Duration.ofMillis(5), false);
        health.record(Duration.ofMillis(5), false);

        assertThat(health.traffic().errorRate()).isEqualTo(0.25);
    }

    @Test
    void p50AndRequestsPerMinuteOverTheWindow() {
        for (int millis : new int[] {10, 20, 30, 40, 500}) {
            health.record(Duration.ofMillis(millis), false);
        }

        assertThat(health.traffic().p50Ms()).isEqualTo(30);
        assertThat(health.traffic().p95Ms()).isEqualTo(500);
        assertThat(health.traffic().requestsPerMinute()).isEqualTo(1.0);
    }

    @Test
    void theWindowHasAFixedSizeAndTheRateStaysRight() {
        for (int i = 0; i < 20_000; i++) {
            nanos.addAndGet(Duration.ofMillis(3).toNanos());
            health.record(Duration.ofMillis(1), false);
        }

        assertThat(health.traffic().requests()).isEqualTo(10_000);
        // Uma a cada 3 ms são 20 mil por minuto.
        assertThat(health.traffic().requestsPerMinute()).isBetween(19_900.0, 20_100.0);
    }

    @Test
    void remembersWhenTheStateChanged() {
        assertThat(health.lastChangeAt()).isNull();
        probe(true, 10);
        health.probed(true, Duration.ofMillis(10), NOW.plusSeconds(5));
        assertThat(health.lastChangeAt()).isEqualTo(NOW);

        health.probed(true, Duration.ofMillis(900), NOW.plusSeconds(10));
        assertThat(health.lastChangeAt()).isEqualTo(NOW.plusSeconds(10));
        assertThat(health.check().checkedAt()).isEqualTo(NOW.plusSeconds(10));
    }

    private void probe(boolean ok, long millis) {
        health.probed(ok, Duration.ofMillis(millis), NOW);
    }
}

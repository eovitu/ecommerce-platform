package com.ecommerce.gateway;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * As checagens decidem o estado; o tráfego encaminhado alimenta latência, taxa de erro e volume.
 * As duas medidas ficam separadas para a checagem não entrar na conta das requisições.
 */
class ServiceHealth {

    enum Status { UP, SLOW, DOWN, UNKNOWN }

    record Traffic(Long p50Ms, Long p95Ms, double errorRate, int requests, double requestsPerMinute) {
    }

    record Check(Status status, Instant checkedAt, Long latencyMs) {
    }

    private record Sample(long at, long millis, boolean failed) {
    }

    private static final Duration WINDOW = Duration.ofMinutes(5);
    private static final int MIN_REQUESTS_FOR_P95 = 20;
    // Teto de memória: acima disso a janela fica mais curta que cinco minutos.
    private static final int MAX_SAMPLES = 10_000;

    private final LongSupplier nanoTime;
    private final Duration slowCheck;
    private final Duration slowP95;
    private final Deque<Sample> samples = new ArrayDeque<>();
    private Check check = new Check(Status.UNKNOWN, null, null);
    private Instant lastChangeAt;
    private int failures;

    ServiceHealth(LongSupplier nanoTime, Duration slowCheck, Duration slowP95) {
        this.nanoTime = nanoTime;
        this.slowCheck = slowCheck;
        this.slowP95 = slowP95;
    }

    synchronized void record(Duration latency, boolean failed) {
        if (samples.size() == MAX_SAMPLES) {
            samples.removeFirst();
        }
        samples.addLast(new Sample(nanoTime.getAsLong(), latency.toMillis(), failed));
    }

    synchronized void probed(boolean ok, Duration latency, Instant at) {
        failures = ok ? 0 : failures + 1;
        Status status = check.status();
        if (ok) {
            Traffic traffic = traffic();
            boolean slowTraffic = traffic.requests() >= MIN_REQUESTS_FOR_P95 && traffic.p95Ms() > slowP95.toMillis();
            status = latency.compareTo(slowCheck) > 0 || slowTraffic ? Status.SLOW : Status.UP;
        } else if (failures >= 3) {
            status = Status.DOWN;
        }
        if (status != check.status()) {
            lastChangeAt = at;
        }
        check = new Check(status, at, latency.toMillis());
    }

    synchronized Check check() {
        return check;
    }

    synchronized Instant lastChangeAt() {
        return lastChangeAt;
    }

    Status status() {
        return check().status();
    }

    Instant checkedAt() {
        return check().checkedAt();
    }

    synchronized Traffic traffic() {
        long now = nanoTime.getAsLong();
        long oldest = now - WINDOW.toNanos();
        while (!samples.isEmpty() && samples.peekFirst().at() - oldest < 0) {
            samples.removeFirst();
        }
        int requests = samples.size();
        if (requests == 0) {
            return new Traffic(null, null, 0, 0, 0);
        }
        long[] latencies = samples.stream().mapToLong(Sample::millis).sorted().toArray();
        long failed = samples.stream().filter(Sample::failed).count();
        // Com a janela cheia, o volume vale para o tempo que ela ainda cobre.
        long span = requests < MAX_SAMPLES ? WINDOW.toNanos() : Math.max(1, now - samples.peekFirst().at());
        return new Traffic(percentile(latencies, 0.50), percentile(latencies, 0.95), (double) failed / requests,
                requests, requests * (double) Duration.ofMinutes(1).toNanos() / span);
    }

    private static long percentile(long[] sorted, double share) {
        return sorted[(int) Math.ceil(sorted.length * share) - 1];
    }

    synchronized void clearTraffic() {
        samples.clear();
    }
}

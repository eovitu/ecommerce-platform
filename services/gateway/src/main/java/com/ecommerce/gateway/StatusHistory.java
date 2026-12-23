package com.ecommerce.gateway;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Estado de cada serviço por minuto, na última hora. Vale o pior do minuto, para uma queda curta aparecer. */
class StatusHistory {

    record Minute(Instant at, Map<Backend, ServiceHealth.Status> states) {
    }

    private static final int MINUTES = 60;

    private final Deque<Minute> minutes = new ArrayDeque<>();

    synchronized void remember(Instant at, Backend backend, ServiceHealth.Status status) {
        Instant minute = at.truncatedTo(ChronoUnit.MINUTES);
        Minute last = minutes.peekLast();
        if (last == null || last.at().isBefore(minute)) {
            Map<Backend, ServiceHealth.Status> states = new EnumMap<>(Backend.class);
            for (Backend each : Backend.values()) {
                states.put(each, ServiceHealth.Status.UNKNOWN);
            }
            last = new Minute(minute, states);
            minutes.addLast(last);
        }
        last.states().merge(backend, status, StatusHistory::worst);
        Instant oldest = last.at().minus(MINUTES - 1, ChronoUnit.MINUTES);
        while (minutes.peekFirst().at().isBefore(oldest)) {
            minutes.removeFirst();
        }
    }

    synchronized List<Minute> minutes() {
        return minutes.stream().map(minute -> new Minute(minute.at(), new EnumMap<>(minute.states()))).toList();
    }

    synchronized void clear() {
        minutes.clear();
    }

    private static ServiceHealth.Status worst(ServiceHealth.Status one, ServiceHealth.Status other) {
        return severity(one) >= severity(other) ? one : other;
    }

    private static int severity(ServiceHealth.Status status) {
        return switch (status) {
            case UNKNOWN -> 0;
            case UP -> 1;
            case SLOW -> 2;
            case DOWN -> 3;
        };
    }
}

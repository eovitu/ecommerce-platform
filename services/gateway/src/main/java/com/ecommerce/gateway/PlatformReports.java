package com.ecommerce.gateway;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** O último /actuator/health/platform de cada serviço: dependências e atraso do Kafka. */
@Component
class PlatformReports {

    record Dependency(String name, String state) {
    }

    /** lag nulo quer dizer desconhecido. */
    record Consumer(String group, String topic, Long lag) {
    }

    private record Report(long receivedAt, List<Dependency> dependencies, Instant computedAt,
            List<Consumer> consumers) {
    }

    // Depois disso o que o serviço disse já não vale.
    private static final long FRESH_NANOS = Duration.ofSeconds(30).toNanos();

    private final JsonMapper json;
    private final LongSupplier nanoTime = System::nanoTime;
    private final Map<Backend, Report> reports = new EnumMap<>(Backend.class);
    private List<Consumer> known = List.of();

    PlatformReports(JsonMapper json) {
        this.json = json;
    }

    void received(Backend backend, byte[] body) {
        JsonNode components = json.readTree(body).path("components");
        if (!components.isObject()) {
            return;
        }
        JsonNode details = components.path("platformEvents").path("details");
        List<Dependency> dependencies = new ArrayList<>();
        for (String name : List.of("db", "elasticsearch")) {
            String state = components.path(name).path("status").asString("");
            if (!state.isEmpty()) {
                dependencies.add(new Dependency(name, state.equals("UP") ? "UP" : "DOWN"));
            }
        }
        details.path("dependencies").properties().forEach(entry -> dependencies.add(new Dependency(
                entry.getKey(), entry.getValue().asString("").equals("UP") ? "UP" : "DOWN")));
        dependencies.sort(Comparator.comparing(Dependency::name));

        String computedAt = details.path("computedAt").asString("");
        List<Consumer> consumers = null;
        if (details.path("lag").isArray()) {
            consumers = details.path("lag").values().stream()
                    .map(entry -> new Consumer(entry.path("group").asString(""), entry.path("topic").asString(""),
                            entry.path("lag").asLong()))
                    .toList();
        }
        synchronized (this) {
            reports.put(backend, new Report(nanoTime.getAsLong(), List.copyOf(dependencies),
                    computedAt.isEmpty() ? null : Instant.parse(computedAt), consumers));
            if (consumers != null) {
                known = consumers.stream().map(one -> new Consumer(one.group(), one.topic(), null)).toList();
            }
        }
    }

    synchronized List<Dependency> dependencies(Backend backend) {
        Report report = reports.get(backend);
        return report != null && fresh(report) ? report.dependencies() : List.of();
    }

    /** O cálculo mais recente entre os serviços. Sem nenhum, os grupos já vistos com atraso desconhecido. */
    synchronized List<Consumer> consumers() {
        return reports.values().stream()
                .filter(report -> fresh(report) && report.consumers() != null)
                .max(Comparator.comparing(Report::computedAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(Report::consumers)
                .orElse(known);
    }

    synchronized void clear() {
        reports.clear();
        known = List.of();
    }

    private boolean fresh(Report report) {
        return nanoTime.getAsLong() - report.receivedAt() < FRESH_NANOS;
    }
}

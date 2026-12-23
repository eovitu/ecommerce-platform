package com.ecommerce.gateway;

import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Responde só com o que já está em memória: não consulta serviço nenhum na hora. */
@RestController
class StatusController {

    record Summary(String name, ServiceHealth.Status status, Instant checkedAt) {
    }

    record Status(List<Summary> services) {
    }

    record Latency(Long p50, Long p95) {
    }

    record Service(String name, ServiceHealth.Status state, Latency latencyMs, double errorRate,
            double requestsPerMinute, Instant lastCheckedAt, Instant lastChangeAt,
            List<PlatformReports.Dependency> dependencies) {
    }

    record Minute(Instant at, Map<String, ServiceHealth.Status> states) {
    }

    record Detail(Instant checkedAt, List<Service> services, List<PlatformReports.Consumer> consumers,
            List<Minute> history) {
    }

    private final Backends backends;
    private final PlatformReports reports;

    StatusController(Backends backends, PlatformReports reports) {
        this.backends = backends;
        this.reports = reports;
    }

    @GetMapping("/api/v1/status")
    Status summary() {
        return new Status(Arrays.stream(Backend.values()).map(backend -> {
            ServiceHealth.Check check = backends.health(backend).check();
            return new Summary(backend.id(), check.status(), check.checkedAt());
        }).toList());
    }

    @GetMapping("/api/v1/admin/status")
    Detail detail() {
        List<Service> services = Arrays.stream(Backend.values()).map(this::service).toList();
        Instant checkedAt = services.stream().map(Service::lastCheckedAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        List<Minute> history = backends.history().minutes().stream().map(minute -> {
            Map<String, ServiceHealth.Status> states = new LinkedHashMap<>();
            minute.states().forEach((backend, status) -> states.put(backend.id(), status));
            return new Minute(minute.at(), states);
        }).toList();
        return new Detail(checkedAt, services, reports.consumers(), history);
    }

    private Service service(Backend backend) {
        ServiceHealth health = backends.health(backend);
        ServiceHealth.Check check = health.check();
        ServiceHealth.Traffic traffic = health.traffic();
        // Sem tráfego, a única medida é o tempo da própria checagem.
        Latency latency = traffic.requests() == 0
                ? new Latency(check.latencyMs(), check.latencyMs())
                : new Latency(traffic.p50Ms(), traffic.p95Ms());
        return new Service(backend.id(), check.status(), latency, traffic.errorRate(),
                Math.round(traffic.requestsPerMinute() * 10) / 10.0, check.checkedAt(), health.lastChangeAt(),
                reports.dependencies(backend));
    }
}

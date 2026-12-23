package com.ecommerce.platform.events;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * O que o gateway mostra ao admin sobre Kafka e Redis. O estado é sempre UP: isto informa,
 * não decide se o serviço está no ar.
 */
class PlatformHealth implements HealthIndicator {

    record Dependency(String name, BooleanSupplier up) {
    }

    private final ConsumerLag lag;
    private final List<Dependency> dependencies;

    PlatformHealth(ConsumerLag lag, List<Dependency> dependencies) {
        this.lag = lag;
        this.dependencies = dependencies;
    }

    @Override
    public Health health() {
        ConsumerLag.Report report = lag.report();
        Map<String, String> states = new TreeMap<>();
        states.put("kafka", state(report.available()));
        dependencies.forEach(dependency -> states.put(dependency.name(), state(dependency.up().getAsBoolean())));
        Health.Builder health = Health.up()
                .withDetail("computedAt", report.computedAt().toString())
                .withDetail("dependencies", states);
        if (report.available()) {
            health.withDetail("lag", report.lag());
        }
        return health.build();
    }

    private static String state(boolean up) {
        return up ? "UP" : "DOWN";
    }
}

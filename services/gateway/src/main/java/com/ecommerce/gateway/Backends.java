package com.ecommerce.gateway;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Estado em memória de cada serviço: o breaker e o que se sabe da saúde dele. */
@Component
class Backends {

    private final Map<Backend, CircuitBreaker> breakers = new EnumMap<>(Backend.class);
    private final Map<Backend, ServiceHealth> health = new EnumMap<>(Backend.class);

    private final StatusHistory history = new StatusHistory();

    Backends(EdgeProperties properties) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(20)
                .minimumNumberOfCalls(10)
                .failureRateThreshold(50)
                .waitDurationInOpenState(properties.breaker().openDuration())
                .permittedNumberOfCallsInHalfOpenState(3)
                .build();
        for (Backend backend : Backend.values()) {
            breakers.put(backend, CircuitBreaker.of(backend.id(), config));
            health.put(backend, new ServiceHealth(System::nanoTime,
                    properties.health().slowCheck(), properties.health().slowP95()));
        }
    }

    CircuitBreaker breaker(Backend backend) {
        return breakers.get(backend);
    }

    ServiceHealth health(Backend backend) {
        return health.get(backend);
    }

    void probed(Backend backend, boolean ok, Duration latency, Instant at) {
        ServiceHealth service = health.get(backend);
        service.probed(ok, latency, at);
        history.remember(at, backend, service.status());
    }

    StatusHistory history() {
        return history;
    }

    void reset() {
        breakers.values().forEach(CircuitBreaker::reset);
        health.values().forEach(ServiceHealth::clearTraffic);
        history.clear();
    }
}

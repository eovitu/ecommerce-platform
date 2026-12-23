package com.ecommerce.gateway;

import io.netty.channel.ChannelOption;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

@Component
class HealthProber {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    // Com o banco fora, o serviço leva até 3 s para dizer isso.
    private static final Duration DETAILS_TIMEOUT = Duration.ofSeconds(4);

    private final EdgeProperties properties;
    private final Backends backends;
    private final PlatformReports reports;
    private final Disposable.Composite loops = Disposables.composite();
    private final HttpClient client = DnsConfig.shortLivedAddresses(HttpClient.create())
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) TIMEOUT.toMillis());

    HealthProber(EdgeProperties properties, Backends backends, PlatformReports reports) {
        this.properties = properties;
        this.backends = backends;
        this.reports = reports;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        // Um laço por serviço e por consulta: uma que demora não atrasa as outras.
        for (Backend backend : Backend.values()) {
            loop(probe(backend));
            loop(details(backend));
        }
    }

    private void loop(Mono<Void> check) {
        loops.add(check.repeatWhen(done -> done.delayElements(properties.health().interval())).subscribe());
    }

    private Mono<Void> probe(Backend backend) {
        URI url = URI.create(backend.url(properties.services()) + "/actuator/health/readiness");
        return Mono.defer(() -> {
            long start = System.nanoTime();
            return client.responseTimeout(TIMEOUT).get().uri(url)
                    .responseSingle((response, body) -> body.then(Mono.just(response.status().code() / 100 == 2)))
                    .timeout(TIMEOUT)
                    .onErrorReturn(false)
                    .defaultIfEmpty(false)
                    .doOnNext(ok -> backends.probed(backend, ok, Duration.ofNanos(System.nanoTime() - start),
                            Instant.now()))
                    .then();
        });
    }

    /** Não decide o estado. Vale o corpo mesmo num 503: é nele que aparece o que está fora. */
    private Mono<Void> details(Backend backend) {
        URI url = URI.create(backend.url(properties.services()) + "/actuator/health/platform");
        return client.responseTimeout(DETAILS_TIMEOUT).get().uri(url)
                .responseSingle((response, body) -> body.asByteArray())
                .timeout(DETAILS_TIMEOUT)
                .doOnNext(body -> reports.received(backend, body))
                // Sem resposta legível, o relatório anterior vence sozinho.
                .onErrorResume(failure -> Mono.empty())
                .then();
    }

    @PreDestroy
    void stop() {
        loops.dispose();
    }
}

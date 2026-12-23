package com.ecommerce.gateway;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Breaker, uma repetição de leitura e medição de uma chamada a um serviço. O filtro de breaker
 * do Spring Cloud Gateway não serve aqui porque troca a resposta de erro do serviço pelo fallback.
 */
class ServiceCallFilter implements GatewayFilter {

    private static final Logger log = LoggerFactory.getLogger(ServiceCallFilter.class);

    private final Backend backend;
    private final Backends backends;
    private final Problems problems;

    ServiceCallFilter(Backend backend, Backends backends, Problems problems) {
        this.backend = backend;
        this.backends = backends;
        this.problems = problems;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return Mono.defer(() -> {
            CircuitBreaker breaker = backends.breaker(backend);
            if (!breaker.tryAcquirePermission()) {
                return problems.unavailable(exchange);
            }
            long start = System.nanoTime();
            return forward(exchange, chain)
                    .doOnSuccess(done -> record(breaker, start, failed(exchange.getResponse()),
                            exchange.getResponse().getStatusCode().is5xxServerError()))
                    .doOnCancel(breaker::releasePermission)
                    .onErrorResume(failure -> failed(exchange, breaker, start, failure));
        });
    }

    private Mono<Void> forward(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!repeatable(exchange.getRequest())) {
            return chain.filter(exchange);
        }
        HttpHeaders before = new HttpHeaders();
        before.addAll(exchange.getResponse().getHeaders());
        return chain.filter(exchange)
                .then(Mono.fromSupplier(() -> HttpStatus.SERVICE_UNAVAILABLE
                        .isSameCodeAs(exchange.getResponse().getStatusCode())))
                .onErrorResume(ServiceCallFilter::connectFailed, failure -> Mono.just(true))
                .flatMap(again -> {
                    if (!again) {
                        return Mono.empty();
                    }
                    ServerWebExchangeUtils.reset(exchange);
                    HttpHeaders headers = exchange.getResponse().getHeaders();
                    headers.clear();
                    headers.addAll(before);
                    exchange.getResponse().setStatusCode(null);
                    return chain.filter(exchange);
                });
    }

    private static boolean failed(ServerHttpResponse response) {
        return response.getStatusCode().is5xxServerError() && !refusedOnPurpose(response);
    }

    /** 503 com Retry-After é o serviço se protegendo de um pico: abrir o breaker derrubaria o resto dele. */
    private static boolean refusedOnPurpose(ServerHttpResponse response) {
        return HttpStatus.SERVICE_UNAVAILABLE.isSameCodeAs(response.getStatusCode())
                && response.getHeaders().containsHeader(HttpHeaders.RETRY_AFTER);
    }

    private static boolean repeatable(ServerHttpRequest request) {
        HttpMethod method = request.getMethod();
        // Um corpo já consumido não pode ser enviado de novo.
        return (method == HttpMethod.GET || method == HttpMethod.HEAD)
                && request.getHeaders().getContentLength() <= 0
                && !request.getHeaders().containsHeader(HttpHeaders.TRANSFER_ENCODING);
    }

    private Mono<Void> failed(ServerWebExchange exchange, CircuitBreaker breaker, long start, Throwable failure) {
        boolean timeout = failure instanceof ResponseStatusException status
                && status.getStatusCode().isSameCodeAs(HttpStatus.GATEWAY_TIMEOUT);
        if (!timeout && !hasCause(failure, IOException.class)) {
            // Não veio do serviço, então não conta contra ele.
            breaker.releasePermission();
            return Mono.error(failure);
        }
        record(breaker, start, true, true);
        log.warn("service_call_failed service={} correlationId={} cause={}",
                backend.id(), exchange.getAttribute(CorrelationIdWebFilter.ATTRIBUTE), failure.toString());
        return timeout
                ? problems.write(exchange, HttpStatus.GATEWAY_TIMEOUT, "GATEWAY_TIMEOUT",
                        "Tempo esgotado", "O serviço demorou demais para responder.")
                : problems.unavailable(exchange);
    }

    private void record(CircuitBreaker breaker, long start, boolean failed, boolean error) {
        long nanos = System.nanoTime() - start;
        if (failed) {
            breaker.onError(nanos, TimeUnit.NANOSECONDS, new IOException("service failure"));
        } else {
            breaker.onSuccess(nanos, TimeUnit.NANOSECONDS);
        }
        backends.health(backend).record(Duration.ofNanos(nanos), error);
    }

    private static boolean connectFailed(Throwable failure) {
        return hasCause(failure, ConnectException.class) || hasCause(failure, UnknownHostException.class);
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}

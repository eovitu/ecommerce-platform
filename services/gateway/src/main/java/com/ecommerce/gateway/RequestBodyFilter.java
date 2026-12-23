package com.ecommerce.gateway;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeoutException;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Recebe o corpo inteiro antes de chamar o serviço. Um cliente que manda demais, devagar ou desiste
 * no meio não ocupa o serviço, e a desistência não conta como falha dele no breaker.
 */
class RequestBodyFilter implements GatewayFilter {

    static final int LIMIT = 64 * 1024;
    /** Só para o envio de imagem, por um ADMIN. */
    static final int UPLOAD_LIMIT = 6 * 1024 * 1024;
    // Cada envio fica inteiro na memória até o catalog responder, e o contêiner tem 384 MB.
    private static final int MAX_UPLOADS = 4;
    static final String UPLOAD_PATH = "/api/v1/admin/products/{id}/images";
    private static final PathPattern IMAGE_UPLOAD = PathPatternParser.defaultInstance.parse(UPLOAD_PATH);

    private final Duration timeout;
    private final Duration uploadTimeout;
    private final Semaphore uploads = new Semaphore(MAX_UPLOADS);
    private final Problems problems;

    RequestBodyFilter(Duration timeout, Duration uploadTimeout, Problems problems) {
        this.timeout = timeout;
        this.uploadTimeout = uploadTimeout;
        this.problems = problems;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        PathContainer path = request.getPath().pathWithinApplication();
        if (request.getMethod() != HttpMethod.POST || !IMAGE_UPLOAD.matches(path)) {
            return receive(exchange, chain, LIMIT, timeout);
        }
        // O Spring Security já barrou quem não é ADMIN. Conferido de novo para o limite maior não depender disso.
        return exchange.getPrincipal().ofType(JwtAuthenticationToken.class)
                .map(user -> user.getAuthorities().stream()
                        .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority())))
                .defaultIfEmpty(false)
                .flatMap(admin -> admin ? upload(exchange, chain) : receive(exchange, chain, LIMIT, timeout));
    }

    private Mono<Void> upload(ServerWebExchange exchange, GatewayFilterChain chain) {
        return Mono.defer(() -> {
            if (!uploads.tryAcquire()) {
                exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, "5");
                return problems.unavailable(exchange);
            }
            return receive(exchange, chain, UPLOAD_LIMIT, uploadTimeout).doFinally(signal -> uploads.release());
        });
    }

    private Mono<Void> receive(ServerWebExchange exchange, GatewayFilterChain chain, int limit, Duration deadline) {
        HttpHeaders headers = exchange.getRequest().getHeaders();
        boolean chunked = headers.containsHeader(HttpHeaders.TRANSFER_ENCODING);
        if (headers.getContentLength() > limit) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE));
        }
        if (headers.getContentLength() <= 0 && !chunked) {
            return chain.filter(exchange);
        }
        return DataBufferUtils.join(exchange.getRequest().getBody(), limit)
                .map(RequestBodyFilter::bytes)
                .defaultIfEmpty(new byte[0])
                .timeout(deadline)
                .onErrorMap(failure -> new ResponseStatusException(reason(failure), null, failure))
                .flatMap(body -> chain.filter(exchange.mutate().request(received(exchange, body)).build()));
    }

    private static HttpStatus reason(Throwable failure) {
        if (failure instanceof DataBufferLimitException) {
            return HttpStatus.CONTENT_TOO_LARGE;
        }
        return failure instanceof TimeoutException ? HttpStatus.REQUEST_TIMEOUT : HttpStatus.BAD_REQUEST;
    }

    private static byte[] bytes(DataBuffer buffer) {
        byte[] bytes = new byte[buffer.readableByteCount()];
        buffer.read(bytes);
        DataBufferUtils.release(buffer);
        return bytes;
    }

    private static ServerHttpRequest received(ServerWebExchange exchange, byte[] body) {
        HttpHeaders headers = new HttpHeaders();
        headers.addAll(exchange.getRequest().getHeaders());
        headers.remove(HttpHeaders.TRANSFER_ENCODING);
        headers.setContentLength(body.length);
        return new ServerHttpRequestDecorator(exchange.getRequest()) {
            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }

            @Override
            public Flux<DataBuffer> getBody() {
                return Flux.defer(() -> Flux.just(exchange.getResponse().bufferFactory().wrap(body)));
            }
        };
    }
}

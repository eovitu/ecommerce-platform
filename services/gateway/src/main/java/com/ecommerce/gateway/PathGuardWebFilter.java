package com.ecommerce.gateway;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.UriUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

/**
 * Só deixa passar caminho conhecido e escrito de um único jeito. Precisa vir antes do Spring
 * Security, que responderia 400 ou 401 onde o contrato pede 404.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
class PathGuardWebFilter implements WebFilter {

    private final List<PathPattern> known;
    private final ApplicationContext application;
    private final Problems problems;

    PathGuardWebFilter(ApplicationContext application, Problems problems,
            @Value("${gateway.swagger.enabled:false}") boolean swagger) {
        this.known = Stream.of(
                        Arrays.stream(Backend.values()).flatMap(backend -> backend.paths().stream()),
                        Stream.of("/api/v1/status", "/api/v1/admin/status"),
                        swagger ? SwaggerConfig.PATHS.stream() : Stream.<String>empty())
                .flatMap(paths -> paths)
                .map(PathPatternParser.defaultInstance::parse)
                .toList();
        this.application = application;
        this.problems = problems;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getURI().getRawPath();
        return allowed(exchange, path) ? chain.filter(exchange) : problems.notFound(exchange);
    }

    private boolean allowed(ServerWebExchange exchange, String path) {
        if (!unambiguous(path)) {
            return false;
        }
        // A porta de gestão tem contexto próprio, mas herda os filtros e as rotas deste.
        if (exchange.getApplicationContext() != application) {
            return path.equals("/actuator/health") || path.startsWith("/actuator/health/");
        }
        PathContainer parsed = PathContainer.parsePath(path);
        return known.stream().anyMatch(pattern -> pattern.matches(parsed));
    }

    /** Recusa tudo que um serviço poderia ler como outro caminho depois de decodificar. */
    private static boolean unambiguous(String path) {
        if (!path.startsWith("/")) {
            return false;
        }
        String[] segments = path.substring(1).split("/", -1);
        for (int i = 0; i < segments.length; i++) {
            if (segments[i].isEmpty() && i < segments.length - 1) {
                return false;
            }
            String decoded;
            try {
                decoded = UriUtils.decode(segments[i], StandardCharsets.UTF_8);
            } catch (IllegalArgumentException invalidEncoding) {
                return false;
            }
            if (decoded.equals(".") || decoded.equals("..") || decoded.chars().anyMatch(
                    c -> c == '/' || c == '\\' || c == ';' || c == '%' || c == 0xFFFD || Character.isISOControl(c))) {
                return false;
            }
        }
        return true;
    }
}

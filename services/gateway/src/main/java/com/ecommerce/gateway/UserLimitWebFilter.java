package com.ecommerce.gateway;

import java.util.List;
import java.util.Optional;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Limite por conta, depois do Spring Security: vale para a mesma pessoa em vários endereços. */
@Component
@Order(0)
class UserLimitWebFilter implements WebFilter {

    private final ApplicationContext application;
    private final RateLimiter limiter;
    private final EdgeProperties.Limits limits;

    UserLimitWebFilter(ApplicationContext application, RateLimiter limiter, EdgeProperties properties) {
        this.application = application;
        this.limiter = limiter;
        this.limits = properties.limits();
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        // A porta de gestão herda os filtros.
        if (exchange.getApplicationContext() != application) {
            return chain.filter(exchange);
        }
        return exchange.getPrincipal().ofType(JwtAuthenticationToken.class)
                .map(user -> Optional.of(user.getName()))
                .defaultIfEmpty(Optional.empty())
                .flatMap(user -> user.isEmpty() ? chain.filter(exchange) : limiter.apply(exchange,
                        List.of(new RateLimiter.Use("user:" + user.get(), limits.user())), chain.filter(exchange)));
    }
}

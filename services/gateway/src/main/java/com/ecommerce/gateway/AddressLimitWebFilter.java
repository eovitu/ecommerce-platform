package com.ecommerce.gateway;

import java.util.ArrayList;
import java.util.List;
import org.springframework.context.ApplicationContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

/** Limite por endereço, antes de gastar CPU conferindo o token. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 4)
class AddressLimitWebFilter implements WebFilter {

    private static final PathPattern LOGIN = PathPatternParser.defaultInstance.parse("/api/v1/auth/login");
    private static final PathPattern REGISTER = PathPatternParser.defaultInstance.parse("/api/v1/auth/register");
    private static final PathPattern REFRESH = PathPatternParser.defaultInstance.parse("/api/v1/auth/refresh");

    private final ApplicationContext application;
    private final RateLimiter limiter;
    private final EdgeProperties.Limits limits;

    AddressLimitWebFilter(ApplicationContext application, RateLimiter limiter, EdgeProperties properties) {
        this.application = application;
        this.limiter = limiter;
        this.limits = properties.limits();
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String address = exchange.getRequest().getHeaders().getFirst(ClientHeadersWebFilter.CLIENT_IP);
        // A porta de gestão herda os filtros e só serve a checagem de saúde.
        if (address == null || exchange.getApplicationContext() != application) {
            return chain.filter(exchange);
        }
        List<RateLimiter.Use> uses = new ArrayList<>();
        uses.add(new RateLimiter.Use("ip:" + address, limits.ip()));
        if (exchange.getRequest().getMethod() == HttpMethod.POST) {
            PathContainer path = exchange.getRequest().getPath().pathWithinApplication();
            if (LOGIN.matches(path)) {
                uses.add(new RateLimiter.Use("login:" + address, limits.login()));
            } else if (REGISTER.matches(path)) {
                uses.add(new RateLimiter.Use("register:" + address, limits.register()));
            } else if (REFRESH.matches(path)) {
                uses.add(new RateLimiter.Use("refresh:" + address, limits.refresh()));
            }
        }
        return limiter.apply(exchange, uses, chain.filter(exchange));
    }
}

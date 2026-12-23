package com.ecommerce.gateway;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.cloud.gateway.filter.headers.HttpHeadersFilter;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

/** Correlação e CORS são do gateway; a cópia que vier de um serviço sairia duplicada. */
@Component
class UpstreamHeadersFilter implements HttpHeadersFilter {

    @Override
    public HttpHeaders filter(HttpHeaders upstream, ServerWebExchange exchange) {
        HttpHeaders result = new HttpHeaders();
        upstream.forEach((name, values) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("vary")) {
                List<String> others = values.stream()
                        .flatMap(value -> Arrays.stream(value.split(",")))
                        .map(String::trim)
                        .filter(token -> !token.equalsIgnoreCase(HttpHeaders.ORIGIN)
                                && !token.toLowerCase(Locale.ROOT).startsWith("access-control-request-"))
                        .distinct()
                        .toList();
                if (!others.isEmpty()) {
                    result.addAll(name, others);
                }
            } else if (!lower.equals("x-correlation-id") && !lower.startsWith("access-control-")) {
                result.addAll(name, values);
            }
        });
        return result;
    }

    @Override
    public boolean supports(Type type) {
        return type == Type.RESPONSE;
    }
}

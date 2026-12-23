package com.ecommerce.gateway;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Os serviços confiam no X-Client-Ip, então só o gateway pode escrevê-lo. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 3)
class ClientHeadersWebFilter implements WebFilter {

    static final String CLIENT_IP = "X-Client-Ip";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        return chain.filter(exchange.mutate()
                .request(request -> request.headers(headers -> {
                    headers.headerNames().stream().filter(ClientHeadersWebFilter::forged).toList()
                            .forEach(headers::remove);
                    // Senão o cliente listaria X-Client-Ip aqui para o proxy descartá-lo.
                    headers.remove(HttpHeaders.CONNECTION);
                    if (remote != null) {
                        headers.set(CLIENT_IP, address(remote.getAddress()));
                    }
                }))
                .build());
    }

    /** Quem tem IPv6 recebe uma rede /64 inteira: contar por endereço seria não contar. */
    static String address(InetAddress remote) {
        if (!(remote instanceof Inet6Address)) {
            return remote.getHostAddress();
        }
        ShortBuffer groups = ByteBuffer.wrap(remote.getAddress()).asShortBuffer();
        return "%x:%x:%x:%x::/64".formatted(groups.get(0), groups.get(1), groups.get(2), groups.get(3));
    }

    private static boolean forged(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.equals("x-client-ip") || lower.equals("forwarded") || lower.startsWith("x-forwarded-");
    }
}

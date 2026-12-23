package com.ecommerce.gateway;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("gateway")
public record EdgeProperties(Services services, Cors cors, Breaker breaker, Health health, Body body,
        Limits limits) {

    public record Services(URI identityUrl, URI catalogUrl, URI orderUrl, URI searchUrl) {
    }

    public record Cors(List<String> allowedOrigins) {
    }

    public record Breaker(Duration openDuration) {
    }

    /** A partir de quanto a checagem ou o p95 das requisições fazem o serviço contar como lento. */
    public record Health(Duration interval, Duration slowCheck, Duration slowP95) {
    }

    /** Prazo para o cliente terminar de enviar o corpo. */
    public record Body(Duration timeout, Duration uploadTimeout, Duration uploadResponseTimeout) {
    }

    /** Por endereço, exceto o último, que é por conta. */
    public record Limits(Limit ip, Limit login, Limit register, Limit refresh, Limit user) {
    }

    /** Aceita uma rajada de burst e repõe uma requisição a cada every. */
    public record Limit(int burst, Duration every) {
    }
}

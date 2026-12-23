package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** Os testes HTTP encurtam os prazos, então os valores de produção são conferidos aqui. */
class DefaultSettingsTest {

    @Test
    void productionValues() throws IOException {
        PropertySource<?> yaml = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml")).getFirst();
        String gateway = "spring.cloud.gateway.server.webflux.";

        assertThat(yaml.getProperty("server.port")).isEqualTo(8080);
        assertThat(yaml.getProperty("management.server.port")).isEqualTo(8081);
        assertThat(yaml.getProperty(gateway + "httpclient.connect-timeout")).isEqualTo(1000);
        assertThat(yaml.getProperty(gateway + "httpclient.response-timeout")).isEqualTo("5s");
        assertThat(yaml.getProperty("gateway.breaker.open-duration")).isEqualTo("10s");
        assertThat(yaml.getProperty("gateway.health.interval")).isEqualTo("5s");
        assertThat(yaml.getProperty("gateway.health.slow-check")).isEqualTo("500ms");
        assertThat(yaml.getProperty("gateway.health.slow-p95")).isEqualTo("1s");
        assertThat(yaml.getProperty("gateway.body.timeout")).isEqualTo("10s");
        assertThat(yaml.getProperty("gateway.body.upload-timeout")).isEqualTo("30s");
        assertThat(yaml.getProperty("gateway.body.upload-response-timeout")).isEqualTo("30s");
        assertThat(yaml.getProperty("gateway.swagger.enabled")).isEqualTo(false);
        assertThat(yaml.getProperty("gateway.limits.ip.burst")).isEqualTo(200);
        assertThat(yaml.getProperty("gateway.limits.ip.every")).isEqualTo("10ms");
        assertThat(yaml.getProperty("gateway.limits.login.burst")).isEqualTo(30);
        assertThat(yaml.getProperty("gateway.limits.login.every")).isEqualTo("2s");
        assertThat(yaml.getProperty("gateway.limits.register.burst")).isEqualTo(10);
        assertThat(yaml.getProperty("gateway.limits.refresh.burst")).isEqualTo(60);
        assertThat(yaml.getProperty("gateway.limits.refresh.every")).isEqualTo("1s");
        assertThat(yaml.getProperty("gateway.limits.user.burst")).isEqualTo(60);
        assertThat(yaml.getProperty("server.netty.idle-timeout")).isEqualTo("60s");
        assertThat(yaml.getProperty("gateway.header-timeout")).isEqualTo("90s");
        assertThat(yaml.getProperty("gateway.jwks-cache-ttl")).isEqualTo("5m");
        assertThat(yaml.getProperty("gateway.cors.allowed-origins")).isEqualTo("http://localhost:3000");
    }
}

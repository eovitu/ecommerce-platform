package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;

@TestPropertySource(properties = {
        "gateway.limits.ip.burst=12", "gateway.limits.ip.every=1h",
        "gateway.limits.login.burst=3", "gateway.limits.login.every=90s",
        "gateway.limits.register.burst=2", "gateway.limits.register.every=1h",
        "gateway.limits.refresh.burst=2", "gateway.limits.refresh.every=90s",
        "gateway.limits.user.burst=4", "gateway.limits.user.every=1h"
})
@Timeout(60)
class RateLimitHttpTest extends GatewayHttpTest {

    private static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:8.12.2-alpine").withExposedPorts(6379);
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String PRODUCTS = "/api/v1/products";

    static {
        REDIS.start();
    }

    @Autowired
    StringRedisTemplate redis;

    @DynamicPropertySource
    static void realRedis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
    }

    @BeforeEach
    void forget() {
        redis.delete(redis.keys("*"));
    }

    @Test
    void refusesTheAddressThatWentOverWithoutCallingTheService() {
        for (int i = 0; i < 12; i++) {
            assertThat(get(PRODUCTS).statusCode()).isEqualTo(200);
        }
        var refused = get(PRODUCTS, "X-Client-Ip", "203.0.113.9", "X-Forwarded-For", "203.0.113.9");

        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(refused.body()).contains("\"code\":\"RATE_LIMITED\"").contains("correlationId");
        assertThat(refused.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow())).isBetween(3500L, 3600L);
        assertThat(CATALOG.hits).hasSize(12);
        // Um token inválido não ganha tratamento diferente: o limite vem antes.
        assertThat(get(PRODUCTS, bearer(Tokens.foreignKey())).statusCode()).isEqualTo(429);
        // A checagem de saúde do contêiner não conta.
        assertThat(rawStatus(managementPort, "GET", "/actuator/health/readiness", null)).isEqualTo(200);
    }

    @Test
    void loginHasItsOwnLimitHoweverThePathIsWritten() {
        assertThat(send("POST", LOGIN, "{}").statusCode()).isEqualTo(200);
        assertThat(rawStatus(port, "POST", "/api/v1/auth/l%6Fgin", null)).isEqualTo(200);
        assertThat(send("POST", LOGIN + "?x=1", "{}").statusCode()).isEqualTo(200);

        var refused = send("POST", LOGIN, "{}");
        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow())).isBetween(80L, 90L);
        assertThat(rawStatus(port, "POST", "/api/v1/auth/l%6Fgin", null)).isEqualTo(429);

        assertThat(send("POST", "/api/v1/auth/register", "{}").statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/v1/auth/register", "{}").statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/v1/auth/register", "{}").statusCode()).isEqualTo(429);
        assertThat(get(PRODUCTS).statusCode()).isEqualTo(200);
    }

    @Test
    void refreshHasItsOwnLimitHoweverThePathIsWritten() {
        String refresh = "/api/v1/auth/refresh";
        assertThat(send("POST", refresh, null).statusCode()).isEqualTo(200);
        assertThat(rawStatus(port, "POST", "/api/v1/auth/r%65fresh", null)).isEqualTo(200);

        var refused = send("POST", refresh, null);
        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(refused.body()).contains("\"code\":\"RATE_LIMITED\"");
        assertThat(Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow())).isBetween(80L, 90L);
        assertThat(rawStatus(port, "POST", "/api/v1/auth/r%65fresh", null)).isEqualTo(429);
        assertThat(IDENTITY.hits).hasSize(2);
        // O balde é só dele.
        assertThat(send("POST", LOGIN, "{}").statusCode()).isEqualTo(200);
        assertThat(get(PRODUCTS).statusCode()).isEqualTo(200);
    }

    @Test
    void eachAccountHasItsOwnLimit() {
        String busy = Tokens.user();
        for (int i = 0; i < 4; i++) {
            assertThat(get("/api/v1/orders", bearer(busy)).statusCode()).isEqualTo(200);
        }
        assertThat(get("/api/v1/orders", bearer(busy)).statusCode()).isEqualTo(429);
        assertThat(get("/api/v1/orders", bearer(Tokens.user())).statusCode()).isEqualTo(200);
        assertThat(get(PRODUCTS).statusCode()).isEqualTo(200);
    }

    @Test
    void theBucketRefillsAndItsKeyExpires() {
        for (int i = 0; i < 3; i++) {
            send("POST", LOGIN, "{}");
        }
        String key = redis.keys("rate:login:*").iterator().next();
        assertThat(redis.getExpire(key)).isBetween(260L, 270L);
        // Como se a última tentativa tivesse sido há um minuto e meio.
        long at = Long.parseLong(redis.opsForHash().get(key, "at").toString());
        redis.opsForHash().put(key, "at", Long.toString(at - 90_000));

        assertThat(send("POST", LOGIN, "{}").statusCode()).isEqualTo(200);
        assertThat(send("POST", LOGIN, "{}").statusCode()).isEqualTo(429);
    }

    @Test
    void anIpv6NetworkCountsAsOneAddress() throws UnknownHostException {
        assertThat(ClientHeadersWebFilter.address(InetAddress.getByName("2001:db8:1:2:aaaa::1")))
                .isEqualTo(ClientHeadersWebFilter.address(InetAddress.getByName("2001:db8:1:2:bbbb::9")))
                .isEqualTo("2001:db8:1:2::/64");
        assertThat(ClientHeadersWebFilter.address(InetAddress.getByName("2001:db8:1:3::1")))
                .isEqualTo("2001:db8:1:3::/64");
        assertThat(ClientHeadersWebFilter.address(InetAddress.getByName("::ffff:192.0.2.7"))).isEqualTo("192.0.2.7");
    }

    /** Pausado, o Redis aceita a conexão e não responde. */
    @Test
    void withRedisHangingEverythingPassesAndOnlyTheFirstRequestWaits() {
        get(PRODUCTS);
        var docker = REDIS.getDockerClient();
        docker.pauseContainerCmd(REDIS.getContainerId()).exec();
        try {
            assertThat(get(PRODUCTS).statusCode()).isEqualTo(200);
            long began = System.nanoTime();
            for (int i = 0; i < 20; i++) {
                assertThat(get(PRODUCTS).statusCode()).isEqualTo(200);
            }
            assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofMillis(1500));
        } finally {
            docker.unpauseContainerCmd(REDIS.getContainerId()).exec();
        }
        await().atMost(Duration.ofSeconds(15))
                .until(() -> get(PRODUCTS).statusCode() == 429);
    }
}

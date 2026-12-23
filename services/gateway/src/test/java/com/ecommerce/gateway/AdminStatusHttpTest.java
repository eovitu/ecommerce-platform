package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(properties = {"gateway.health.interval=100ms", "gateway.health.slow-check=300ms"})
class AdminStatusHttpTest extends GatewayHttpTest {

    @Autowired
    JsonMapper json;

    @Test
    void showsServicesDependenciesLagAndHistory() {
        ORDER.platform = report("2026-12-22T12:00:00Z", "UP",
                ",\"lag\":[{\"group\":\"order\",\"topic\":\"catalog.product.v1\",\"lag\":7}]");
        CATALOG.platform = report("2026-12-22T11:59:00Z", "UP",
                ",\"lag\":[{\"group\":\"order\",\"topic\":\"catalog.product.v1\",\"lag\":99}]");
        SEARCH.readiness = StubService.Reply.of(200).after(500);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            JsonNode status = status();
            assertThat(service(status, "order").get("state").asString()).isEqualTo("UP");
            assertThat(service(status, "search").get("state").asString()).isEqualTo("SLOW");
            // A resposta mais recente vale.
            assertThat(status.get("consumers").toString())
                    .isEqualTo("[{\"group\":\"order\",\"topic\":\"catalog.product.v1\",\"lag\":7}]");
            assertThat(service(status, "order").get("dependencies").toString()).isEqualTo(
                    "[{\"name\":\"db\",\"state\":\"UP\"},{\"name\":\"kafka\",\"state\":\"UP\"},"
                            + "{\"name\":\"redis\",\"state\":\"DOWN\"}]");
            assertThat(service(status, "identity").get("dependencies").toString()).isEqualTo("[]");
        });

        JsonNode status = status();
        assertThat(Instant.parse(status.get("checkedAt").asString())).isAfter(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(status.get("services").values()).extracting(one -> one.get("name").asString())
                .containsExactly("identity", "catalog", "order", "search");
        JsonNode order = service(status, "order");
        assertThat(order.propertyNames()).containsExactly("name", "state", "latencyMs", "errorRate",
                "requestsPerMinute", "lastCheckedAt", "lastChangeAt", "dependencies");
        assertThat(order.get("latencyMs").get("p50").asLong()).isNotNegative();
        assertThat(order.get("latencyMs").get("p95").asLong()).isNotNegative();
        assertThat(order.get("requestsPerMinute").asDouble()).isZero();
        JsonNode last = status.get("history").get(status.get("history").size() - 1);
        assertThat(Instant.parse(last.get("at").asString()).getEpochSecond() % 60).isZero();
        assertThat(last.get("states").propertyNames()).containsExactly("identity", "catalog", "order", "search");
    }

    @Test
    void kafkaOutIsAnUnknownLagNeverZero() {
        ORDER.platform = report("2026-12-22T12:00:00Z", "UP",
                ",\"lag\":[{\"group\":\"order\",\"topic\":\"catalog.product.v1\",\"lag\":0}]");
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(status().get("consumers").toString()).contains("\"lag\":0"));

        ORDER.platform = report("2026-12-22T12:01:00Z", "DOWN", "");

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(status().get("consumers").toString())
                .isEqualTo("[{\"group\":\"order\",\"topic\":\"catalog.product.v1\",\"lag\":null}]"));
    }

    @Test
    void aServiceWithItsDatabaseOutStillSaysWhy() {
        ORDER.platform = new StubService.Reply(503,
                "{\"status\":\"DOWN\",\"components\":{\"db\":{\"status\":\"DOWN\"}}}", List.of(), 0);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(service(status(), "order").get("dependencies").toString())
                        .isEqualTo("[{\"name\":\"db\",\"state\":\"DOWN\"}]"));
    }

    @Test
    void answersQuicklyWithEverythingOutAndThePublicSummaryShowsNoDetail() {
        IDENTITY.stop();
        CATALOG.stop();
        ORDER.stop();
        SEARCH.stop();

        long start = System.nanoTime();
        assertThat(get("/api/v1/admin/status", bearer(Tokens.admin())).statusCode()).isEqualTo(200);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        assertThat(get("/api/v1/status").body())
                .doesNotContain("latencyMs", "errorRate", "dependencies", "consumers", "history", "lag");
    }

    private static StubService.Reply report(String at, String kafka, String lag) {
        return new StubService.Reply(200, "{\"status\":\"UP\",\"components\":{\"db\":{\"status\":\"UP\"},"
                + "\"diskSpace\":{\"status\":\"UP\"},\"platformEvents\":{\"status\":\"UP\",\"details\":{"
                + "\"computedAt\":\"" + at + "\",\"dependencies\":{\"kafka\":\"" + kafka + "\",\"redis\":\"DOWN\"}"
                + lag + "}}}}", List.of(), 0);
    }

    private JsonNode status() {
        var response = get("/api/v1/admin/status", bearer(Tokens.admin()));
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body());
    }

    private static JsonNode service(JsonNode status, String name) {
        return status.get("services").values().stream()
                .filter(one -> one.get("name").asString().equals(name)).findFirst().orElseThrow();
    }
}

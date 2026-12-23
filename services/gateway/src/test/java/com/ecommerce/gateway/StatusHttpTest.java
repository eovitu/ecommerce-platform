package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

class StatusHttpTest {

    @Nested
    class BeforeAnyAnswer extends GatewayHttpTest {

        @Test
        void answersWithEveryServiceDown() {
            IDENTITY.stop();
            CATALOG.stop();
            ORDER.stop();
            SEARCH.stop();

            // Intervalo de 1 h: houve no máximo uma checagem, que não basta para declarar DOWN.
            String body = get("/api/v1/status").body();

            assertThat(body).startsWith("{\"services\":[")
                    .contains("\"name\":\"identity\"", "\"name\":\"catalog\"", "\"name\":\"order\"",
                            "\"name\":\"search\"")
                    .contains("checkedAt")
                    .doesNotContain("latencyMs", "errorRate", "DOWN", "SLOW");
        }
    }

    @Nested
    @TestPropertySource(properties = {"gateway.health.interval=100ms", "gateway.test.context=probing"})
    class WhileProbing extends GatewayHttpTest {

        @Test
        void showsUpSlowDownAndRecovery() {
            await("UP").atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(get("/api/v1/status").body())
                    .contains(state("identity", "UP"), state("catalog", "UP"), state("order", "UP"),
                            state("search", "UP")));

            IDENTITY.stop();
            CATALOG.readiness = StubService.Reply.of(200).after(700);
            ORDER.readiness = StubService.Reply.of(503);
            SEARCH.readiness = StubService.Reply.of(503);

            await("SLOW and DOWN").atMost(Duration.ofSeconds(30))
                    .untilAsserted(() -> assertThat(get("/api/v1/status").body())
                            .contains(state("identity", "DOWN"), state("catalog", "SLOW"), state("order", "DOWN"),
                                    state("search", "DOWN")));

            CATALOG.stop();
            ORDER.stop();
            SEARCH.stop();
            await("all down").atMost(Duration.ofSeconds(30))
                    .untilAsserted(() -> assertThat(get("/api/v1/status").body())
                            .contains(state("identity", "DOWN"), state("catalog", "DOWN"), state("order", "DOWN"),
                                    state("search", "DOWN")));
            assertThat(get("/api/v1/status").statusCode()).isEqualTo(200);

            IDENTITY.reset();
            CATALOG.reset();
            ORDER.reset();
            SEARCH.reset();
            await("recovery").atMost(Duration.ofSeconds(30))
                    .untilAsserted(() -> assertThat(get("/api/v1/status").body())
                            .contains(state("identity", "UP"), state("catalog", "UP"), state("order", "UP"),
                                    state("search", "UP")));
        }

        @Test
        void probeTimesOutAfterOneSecondAndIsNotCountedAsTraffic() {
            ORDER.readiness = StubService.Reply.of(200).after(2000);

            await("DOWN").atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                    assertThat(get("/api/v1/status").body()).contains(state("order", "DOWN")));

            assertThat(get("/api/v1/admin/status", bearer(Tokens.admin())).body())
                    .containsPattern("\"name\":\"order\",\"state\":\"DOWN\",\"latencyMs\":\\{\"p50\":\\d+,\"p95\":\\d+\\},"
                            + "\"errorRate\":0\\.0,\"requestsPerMinute\":0\\.0,");
        }

        private String state(String name, String status) {
            return "{\"name\":\"" + name + "\",\"status\":\"" + status + "\"";
        }
    }
}

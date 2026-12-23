package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ResilienceHttpTest extends GatewayHttpTest {

    @ParameterizedTest
    @CsvSource(value = {"POST, {}", "POST, null", "PUT, null", "DELETE, null"}, nullValues = "null")
    void writesAreNeverRetried(String method, String body) {
        CATALOG.behaviour = hit -> StubService.Reply.of(503);

        assertThat(send(method, "/api/v1/admin/products", body, bearer(Tokens.admin())).statusCode()).isEqualTo(503);

        assertThat(CATALOG.hits).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "DELETE"})
    void writesAreSentOnceWhenTheConnectionBreaks(String method) {
        // Uma requisição antes deixa uma conexão no pool, que o envio seguinte reaproveita.
        CATALOG.behaviour = hit -> {
            if (hit.method().equals("GET")) {
                return StubService.Reply.of(200);
            }
            throw new IllegalStateException("fecha a conexão sem responder");
        };
        get("/api/v1/products");

        HttpResponse<String> response =
                send(method, "/api/v1/admin/products/abc", null, bearer(Tokens.admin()));

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        assertThat(CATALOG.hits).filteredOn(hit -> hit.method().equals(method)).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD"})
    void readsAreRetriedOnceOn503(String method) {
        CATALOG.behaviour = hit -> StubService.Reply.of(503).with("Retry-After", "2");

        HttpResponse<String> response = send(method, "/api/v1/products", null);

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().allValues("Retry-After")).containsExactly("2");
        assertThat(CATALOG.hits).hasSize(2);
    }

    @Test
    void theRetryAnswerReplacesTheFirstOne() {
        CATALOG.behaviour = hit -> CATALOG.hits.size() == 1
                ? StubService.Reply.of(503).with("Retry-After", "2").with("Vary", "Accept-Encoding")
                : new StubService.Reply(200, "segunda", java.util.List.of(), 0).with("X-Try", "2");

        HttpResponse<String> response = get("/api/v1/products", "Origin", "http://localhost:3000");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("segunda");
        assertThat(response.headers().firstValue("Retry-After")).isEmpty();
        assertThat(response.headers().allValues("X-Try")).containsExactly("2");
        assertThat(response.headers().allValues("Vary")).contains("Origin");
        assertThat(response.headers().allValues("X-Correlation-Id")).hasSize(1);
        assertThat(response.headers().allValues("Access-Control-Allow-Origin")).hasSize(1);
    }

    @Test
    void otherErrorStatusesAreNotRetriedAndPassThrough() {
        CATALOG.behaviour = hit -> new StubService.Reply(500, "erro do serviço", java.util.List.of(), 0);

        HttpResponse<String> response = get("/api/v1/products");

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body()).isEqualTo("erro do serviço");
        assertThat(CATALOG.hits).hasSize(1);
    }

    @Test
    void serviceDownAnswers503() {
        ORDER.stop();

        HttpResponse<String> response = get("/api/v1/stock", "X-Correlation-Id", "abcdefgh-1234");

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"",
                "\"correlationId\":\"abcdefgh-1234\"", "Serviço indisponível");
    }

    @Test
    void searchDownAffectsOnlySearch() {
        SEARCH.stop();

        for (int i = 0; i < 12; i++) {
            HttpResponse<String> response = get("/api/v1/search?q=teclado");
            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(response.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        }
        assertThat(get("/api/v1/products").statusCode()).isEqualTo(200);
    }

    @Test
    void searchReadsAreRetriedAndTimeOutLikeTheOthers() {
        SEARCH.behaviour = hit -> StubService.Reply.of(503).with("Retry-After", "2");
        assertThat(get("/api/v1/search").statusCode()).isEqualTo(503);
        assertThat(SEARCH.hits).hasSize(2);

        SEARCH.behaviour = hit -> StubService.Reply.of(200).after(3000);
        assertThat(get("/api/v1/search").statusCode()).isEqualTo(504);
        assertThat(SEARCH.hits).hasSize(3);
    }

    @Test
    void slowServiceAnswers504WithoutRetry() {
        ORDER.behaviour = hit -> StubService.Reply.of(200).after(3000);

        HttpResponse<String> response = get("/api/v1/stock");

        assertThat(response.statusCode()).isEqualTo(504);
        assertThat(response.body()).contains("\"code\":\"GATEWAY_TIMEOUT\"", "\"status\":504");
        assertThat(ORDER.hits).hasSize(1);
    }

    @Test
    void hangingServiceDoesNotDelayOthersAndOpensOnlyItsOwnBreaker() throws Exception {
        ORDER.behaviour = hit -> StubService.Reply.of(200).after(3000);
        var hanging = java.util.stream.IntStream.range(0, 40)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> get("/api/v1/stock").statusCode()))
                .toList();
        Thread.sleep(200);

        long start = System.nanoTime();
        assertThat(get("/api/v1/products").statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/users/me", bearer(Tokens.user())).statusCode()).isEqualTo(200);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1000);

        for (var request : hanging) {
            assertThat(request.get(30, TimeUnit.SECONDS)).isIn(503, 504);
        }
        int reached = ORDER.hits.size();
        assertThat(get("/api/v1/stock").statusCode()).isEqualTo(503);
        assertThat(ORDER.hits).hasSize(reached);
        assertThat(get("/api/v1/products").statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/users/me", bearer(Tokens.user())).statusCode()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 404, 409, 422, 429})
    void clientErrorsNeverOpenTheBreaker(int status) {
        ORDER.behaviour = hit -> StubService.Reply.of(status);

        for (int i = 0; i < 30; i++) {
            assertThat(get("/api/v1/stock").statusCode()).isEqualTo(status);
        }

        assertThat(ORDER.hits).hasSize(30);
    }

    @Test
    void controlledRefusalNeverOpensTheBreaker() {
        ORDER.behaviour = hit -> StubService.Reply.of(503).with("Retry-After", "2");

        for (int i = 0; i < 30; i++) {
            assertThat(get("/api/v1/stock").body()).contains("\"ok\":true");
        }

        // Cada leitura chega duas vezes, por causa da repetição.
        assertThat(ORDER.hits).hasSize(60);
    }

    @Test
    void breakerNeedsTenCallsThenOpensAndRecovers() throws Exception {
        ORDER.behaviour = hit -> StubService.Reply.of(500);
        for (int i = 0; i < 10; i++) {
            assertThat(get("/api/v1/stock").statusCode()).isEqualTo(500);
        }
        HttpResponse<String> open = get("/api/v1/stock");
        assertThat(open.statusCode()).isEqualTo(503);
        assertThat(open.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        assertThat(ORDER.hits).hasSize(10);

        ORDER.behaviour = hit -> StubService.Reply.of(200);
        assertThat(get("/api/v1/stock").statusCode()).isEqualTo(503);
        Thread.sleep(1200);

        for (int i = 0; i < 15; i++) {
            assertThat(get("/api/v1/stock").statusCode()).isEqualTo(200);
        }
    }

    @Test
    void halfOfTheLastTwentyOpensTheBreaker() {
        for (int i = 0; i < 20; i++) {
            int status = i < 11 ? 200 : 500;
            ORDER.behaviour = hit -> StubService.Reply.of(status);
            assertThat(get("/api/v1/stock").statusCode()).isEqualTo(status);
        }
        ORDER.behaviour = hit -> StubService.Reply.of(500);
        assertThat(get("/api/v1/stock").statusCode()).isEqualTo(500);

        assertThat(get("/api/v1/stock").statusCode()).isEqualTo(503);
    }

    @Test
    void trafficMetricsCountServerErrorsAndTimeoutsButNotClientErrors() {
        for (int status : new int[] {200, 404, 409, 500}) {
            CATALOG.behaviour = hit -> StubService.Reply.of(status);
            get("/api/v1/products");
        }
        CATALOG.behaviour = hit -> StubService.Reply.of(200).after(3000);
        get("/api/v1/products");

        String body = get("/api/v1/admin/status", bearer(Tokens.admin())).body();

        assertThat(body).containsPattern("\"name\":\"catalog\",\"state\":\"\\w+\",\"latencyMs\":\\{[^}]*\\},"
                        + "\"errorRate\":0\\.4,\"requestsPerMinute\":1\\.0,")
                .containsPattern("\"name\":\"order\",\"state\":\"\\w+\",\"latencyMs\":\\{[^}]*\\},"
                        + "\"errorRate\":0\\.0,\"requestsPerMinute\":0\\.0,");
    }
}

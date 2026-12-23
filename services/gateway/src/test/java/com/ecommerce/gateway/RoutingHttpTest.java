package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class RoutingHttpTest extends GatewayHttpTest {

    @ParameterizedTest
    @CsvSource({
            "identity, /api/v1/auth/login",
            "identity, /api/v1/users/me",
            "identity, /api/v1/users/me/password",
            "catalog, /api/v1/products",
            "catalog, /api/v1/products/0b0f4c5e-6f0c-4a57-9d0e-0a3f2b9f5a11",
            "catalog, /api/v1/categories",
            "catalog, /api/v1/admin/products",
            "catalog, /api/v1/admin/categories/abc",
            "order, /api/v1/orders",
            "order, /api/v1/orders/abc/payments",
            "order, /api/v1/stock",
            "order, /api/v1/admin/orders/abc/ship",
            "order, /api/v1/admin/stock/abc/replenishments",
            "search, /api/v1/search",
            "search, /api/v1/search/suggest",
            "search, /api/v1/admin/search/reindex",
            "catalog, /api/v1/products/",
            "catalog, /api/v1/products/caf%C3%A9%20novo"
    })
    void routesReachTheRightServiceWithTheSamePath(String service, String path) {
        HttpResponse<String> response = get(path, bearer(Tokens.admin()));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(stub(service).hits).extracting(StubService.Hit::path).containsExactly(path);
        assertThat(IDENTITY.hits.size() + CATALOG.hits.size() + ORDER.hits.size() + SEARCH.hits.size())
                .isEqualTo(1);
    }

    @Test
    void queryStringArrivesUnchanged() {
        String query = "q=a%20b%26c&plus=a+b&sum=1%2B1&pct=100%25&accent=%C3%A9&empty=&list=a,b&cursor=eyJ9%3D%3D";

        assertThat(get("/api/v1/products?" + query).statusCode()).isEqualTo(200);

        assertThat(CATALOG.hits).extracting(StubService.Hit::query).containsExactly(query);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/", "/api", "/api/v1", "/api/v2/products", "/api/v1/productsx", "/API/V1/products",
            "/api/v1/Products", "/api/v1/sales", "/api/v1/searchx", "/api/v1/search/..%2Finternal", "/api/v1/admin", "/api/v1/admin/userz", "/api/v1/media/%2E%2E/internal",
            "/internal/products", "/api/v1/internal/products", "/INTERNAL/products",
            "/%69nternal/products", "/actuator", "/actuator/health", "/actuator/env", "/Actuator/health",
            "/.well-known/jwks.json", "/%2Ewell-known/jwks.json", "/%2ewell-known/jwks.json",
            "/api/v1/.well-known/jwks.json",
            "/api/v1/products/..%2F..%2F..%2Finternal%2Fproducts",
            "/api/v1/products/..%2f..%2f..%2finternal",
            "/api/v1/products%2F..%2Finternal",
            "/api/v1/products/../../../internal/products",
            "/api/v1/products/%2e%2e/%2e%2e/%2e%2e/internal/products",
            "/api/v1/products/%2E%2E/%2E%2E/%2E%2E/internal/products",
            "/api/v1/products/.%2E/internal",
            "/api/v1/products/./abc",
            "/api/v1/products/%2e/abc",
            "/api/v1/products/..;/..;/internal/products",
            "/api/v1/products;/internal",
            "/api/v1/products/abc;jsessionid=1",
            "/api/v1/products/..%3B/internal",
            "/api/v1/products/%3b/internal",
            "//internal/products", "//api/v1/products", "/api//v1/products", "/api/v1/products//abc",
            "/api/v1/products/%2F%2Finternal",
            "/api/v1/products/..%5C..%5Cinternal",
            "/api/v1/products/..%5c..%5cinternal",
            "/api/v1/products/%252e%252e/internal",
            "/api/v1/products/%252F",
            "/api/v1/products/%00",
            "/api/v1/products/abc%0d%0a"
    })
    void anythingElseNeverReachesAService(String path) {
        assertThat(rawStatus(port, "GET", path, Tokens.admin())).isEqualTo(404);
        assertThat(rawStatus(port, "GET", path, null)).isEqualTo(404);
        assertNoServiceWasCalled();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/products/..\\..\\internal", "/api/v1/products/%zz", "/api/v1/products/%2"})
    void brokenTargetsAreRefused(String path) {
        assertThat(rawStatus(port, "GET", path, Tokens.admin())).isIn(400, 404);
        assertNoServiceWasCalled();
    }

    @Test
    void notFoundIsProblemJson() {
        HttpResponse<String> response = get("/internal/products", "X-Correlation-Id", "abcdefgh-1234");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body())
                .contains("\"type\":\"about:blank\"", "\"title\":", "\"status\":404", "\"detail\":",
                        "\"code\":\"NOT_FOUND\"", "\"correlationId\":\"abcdefgh-1234\"")
                .contains("O endereço pedido não existe.");
    }

    @Test
    void clientCannotForgeItsAddress() {
        get("/api/v1/products",
                "X-Client-Ip", "6.6.6.6", "x-client-ip", "7.7.7.7", "X-Forwarded-For", "6.6.6.6",
                "X-Forwarded-Host", "evil", "X-Forwarded-Proto", "https", "X-Forwarded-Prefix", "/x",
                "Forwarded", "for=6.6.6.6");

        StubService.Hit hit = CATALOG.hits.getFirst();
        assertThat(hit.headers().get("X-Client-Ip")).containsExactly("127.0.0.1");
        assertThat(hit.headers().keySet())
                .noneMatch(name -> name.toLowerCase().startsWith("x-forwarded") || name.equalsIgnoreCase("Forwarded"));
    }

    @Test
    void connectionHeaderCannotDropTheClientAddress() {
        try (var socket = new java.net.Socket("127.0.0.1", port)) {
            socket.getOutputStream().write(("GET /api/v1/products HTTP/1.1\r\nHost: localhost\r\n"
                    + "Connection: close, X-Client-Ip, X-Correlation-Id\r\n\r\n").getBytes());
            socket.getInputStream().readAllBytes();
        } catch (java.io.IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }

        assertThat(CATALOG.hits.getFirst().header("X-Client-Ip")).isEqualTo("127.0.0.1");
        assertThat(CATALOG.hits.getFirst().header("X-Correlation-Id")).isNotBlank();
    }

    @Test
    void keepsAValidCorrelationIdAndReturnsItOnce() {
        CATALOG.behaviour = hit -> StubService.Reply.of(200).with("X-Correlation-Id", hit.header("X-Correlation-Id"));

        HttpResponse<String> response = get("/api/v1/products", "X-Correlation-Id", "pedido-12345678");

        assertThat(response.headers().allValues("X-Correlation-Id")).containsExactly("pedido-12345678");
        assertThat(CATALOG.hits.getFirst().headers().get("X-Correlation-Id")).containsExactly("pedido-12345678");
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "has space and more", "inject;0123456789",
            "0123456789012345678901234567890123456789012345678901234567890123456789"})
    void replacesAnInvalidCorrelationId(String invalid) {
        HttpResponse<String> response = get("/api/v1/products", "X-Correlation-Id", invalid);

        String sent = CATALOG.hits.getFirst().header("X-Correlation-Id");
        assertThat(sent).isNotEqualTo(invalid).matches("[A-Za-z0-9-]{8,64}");
        assertThat(response.headers().allValues("X-Correlation-Id")).containsExactly(sent);
    }

    @Test
    void createsACorrelationIdWhenAbsent() {
        HttpResponse<String> response = get("/api/v1/products");

        assertThat(response.headers().allValues("X-Correlation-Id"))
                .containsExactly(CATALOG.hits.getFirst().header("X-Correlation-Id"));
    }

    @Test
    void authorizationCookieAndBodyPassThroughAndCookiesComeBack() {
        IDENTITY.behaviour = hit -> StubService.Reply.of(200)
                .with("Set-Cookie", "refresh_token=new; Path=/api/v1/auth; HttpOnly; Secure; SameSite=Strict")
                .with("Set-Cookie", "other=1")
                .with("Retry-After", "7")
                .with("Idempotency-Replayed", "true");
        String token = Tokens.user();

        HttpResponse<String> response = send("POST", "/api/v1/auth/refresh", "{\"a\":1}",
                "Authorization", "Bearer " + token, "Cookie", "refresh_token=old",
                "Content-Type", "application/json", "Idempotency-Key", "key-12345678");

        StubService.Hit hit = IDENTITY.hits.getFirst();
        assertThat(hit.header("Authorization")).isEqualTo("Bearer " + token);
        assertThat(hit.header("Cookie")).isEqualTo("refresh_token=old");
        assertThat(hit.header("Idempotency-Key")).isEqualTo("key-12345678");
        assertThat(hit.body()).isEqualTo("{\"a\":1}");
        assertThat(response.headers().allValues("Set-Cookie")).containsExactly(
                "refresh_token=new; Path=/api/v1/auth; HttpOnly; Secure; SameSite=Strict", "other=1");
        assertThat(response.headers().firstValue("Retry-After")).hasValue("7");
        assertThat(response.headers().firstValue("Idempotency-Replayed")).hasValue("true");
    }

    @Test
    void managementPortExposesHealthOnly() {
        assertThat(rawStatus(managementPort, "GET", "/actuator/health", null)).isEqualTo(200);
        assertThat(rawStatus(managementPort, "GET", "/actuator/health/liveness", null)).isEqualTo(200);
        assertThat(rawStatus(managementPort, "GET", "/actuator/health/readiness", null)).isEqualTo(200);
        for (String path : List.of("/actuator", "/actuator/env", "/actuator/info", "/actuator/gateway/routes",
                "/api/v1/products", "/api/v1/auth/login", "/api/v1/status")) {
            assertThat(rawStatus(managementPort, "GET", path, Tokens.admin())).as(path).isEqualTo(404);
        }
        assertNoServiceWasCalled();
    }

    private static StubService stub(String name) {
        return switch (name) {
            case "identity" -> IDENTITY;
            case "catalog" -> CATALOG;
            case "order" -> ORDER;
            default -> SEARCH;
        };
    }

    private static void assertNoServiceWasCalled() {
        assertThat(IDENTITY.hits).isEmpty();
        assertThat(CATALOG.hits).isEmpty();
        assertThat(ORDER.hits).isEmpty();
        assertThat(SEARCH.hits).isEmpty();
    }
}

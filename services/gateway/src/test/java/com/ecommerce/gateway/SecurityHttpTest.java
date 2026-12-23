package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SecurityHttpTest extends GatewayHttpTest {

    @ParameterizedTest
    @CsvSource({
            "GET, /api/v1/products, 200, 200, 200",
            "HEAD, /api/v1/products, 200, 200, 200",
            "GET, /api/v1/products/abc, 200, 200, 200",
            "GET, /api/v1/categories, 200, 200, 200",
            "GET, /api/v1/stock, 200, 200, 200",
            "GET, /api/v1/status, 200, 200, 200",
            "GET, /api/v1/search, 200, 200, 200",
            "HEAD, /api/v1/search, 200, 200, 200",
            "GET, /api/v1/search/suggest, 200, 200, 200",
            "POST, /api/v1/search, 401, 200, 200",
            "PUT, /api/v1/search, 401, 200, 200",
            "DELETE, /api/v1/search/suggest, 401, 200, 200",
            "POST, /api/v1/auth/register, 200, 200, 200",
            "POST, /api/v1/auth/login, 200, 200, 200",
            "POST, /api/v1/auth/refresh, 200, 200, 200",
            "POST, /api/v1/auth/logout, 401, 200, 200",
            "GET, /api/v1/auth/login, 401, 200, 200",
            "POST, /api/v1/products, 401, 200, 200",
            "DELETE, /api/v1/categories/abc, 401, 200, 200",
            "GET, /api/v1/users/me, 401, 200, 200",
            "POST, /api/v1/orders, 401, 200, 200",
            "GET, /api/v1/orders/abc, 401, 200, 200",
            "GET, /api/v1/admin/products, 401, 403, 200",
            "POST, /api/v1/admin/categories, 401, 403, 200",
            "GET, /api/v1/admin/orders, 401, 403, 200",
            "POST, /api/v1/admin/stock/abc/replenishments, 401, 403, 200",
            "GET, /api/v1/admin/status, 401, 403, 200",
            "GET, /api/v1/admin/search/reindex, 401, 403, 200",
            "HEAD, /api/v1/admin/search/reindex, 401, 403, 200",
            "POST, /api/v1/admin/search/reindex, 401, 403, 200",
            "GET, /api/v1/%61dmin/products, 401, 403, 200"
    })
    void accessByRole(String method, String path, int anonymous, int user, int admin) {
        assertThat(send(method, path, null).statusCode()).as("anonymous").isEqualTo(anonymous);
        assertThat(send(method, path, null, bearer(Tokens.user())).statusCode()).as("user").isEqualTo(user);
        assertThat(send(method, path, null, bearer(Tokens.admin())).statusCode()).as("admin").isEqualTo(admin);
    }

    @Test
    void badTokensAreRefusedEvenOnPublicRoutes() {
        for (String token : new String[] {Tokens.expired(), Tokens.foreignKey(), Tokens.wrongAudience(),
                Tokens.wrongIssuer(), Tokens.withoutExpiry(), "not-a-jwt"}) {
            assertThat(get("/api/v1/orders", bearer(token)).statusCode()).isEqualTo(401);
            assertThat(get("/api/v1/admin/products", bearer(token)).statusCode()).isEqualTo(401);
            assertThat(get("/api/v1/products", bearer(token)).statusCode()).isEqualTo(401);
        }
        assertThat(ORDER.hits).isEmpty();
        assertThat(CATALOG.hits).isEmpty();
    }

    @Test
    void refusalsAreProblemJson() {
        HttpResponse<String> unauthorized = get("/api/v1/orders", "X-Correlation-Id", "abcdefgh-1234");
        HttpResponse<String> forbidden = get("/api/v1/admin/orders", bearer(Tokens.user()));

        assertThat(unauthorized.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(unauthorized.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");
        assertThat(unauthorized.body()).contains("\"code\":\"UNAUTHORIZED\"", "\"status\":401",
                "\"correlationId\":\"abcdefgh-1234\"");
        assertThat(forbidden.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(forbidden.body()).contains("\"code\":\"FORBIDDEN\"", "Você não tem permissão para esta ação.");
    }

    @Test
    void preflightFromTheShopIsAllowed() {
        HttpResponse<String> response = send("OPTIONS", "/api/v1/orders", null,
                "Origin", "http://localhost:3000", "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "authorization,idempotency-key,content-type");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().allValues("Access-Control-Allow-Origin"))
                .containsExactly("http://localhost:3000");
        assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).hasValue("true");
        assertThat(response.headers().firstValue("Access-Control-Allow-Headers").orElseThrow())
                .contains("authorization", "idempotency-key", "content-type");
        assertThat(ORDER.hits).isEmpty();
    }

    @Test
    void preflightFromElsewhereIsRefused() {
        HttpResponse<String> response = send("OPTIONS", "/api/v1/orders", null,
                "Origin", "http://evil.example", "Access-Control-Request-Method", "POST");

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(ORDER.hits).isEmpty();
    }

    @Test
    void corsHeadersFromAServiceDoNotDuplicate() {
        CATALOG.behaviour = hit -> StubService.Reply.of(200)
                .with("Access-Control-Allow-Origin", "*")
                .with("Access-Control-Allow-Credentials", "true")
                .with("Vary", "Origin, Access-Control-Request-Method")
                .with("Vary", "Access-Control-Request-Headers")
                .with("Vary", "Accept-Encoding");

        HttpResponse<String> response = get("/api/v1/products", "Origin", "http://localhost:3000");

        assertThat(response.headers().allValues("Access-Control-Allow-Origin"))
                .containsExactly("http://localhost:3000");
        assertThat(response.headers().allValues("Access-Control-Allow-Credentials")).containsExactly("true");
        assertThat(response.headers().allValues("Vary").stream()
                .flatMap(value -> java.util.Arrays.stream(value.split(",")))
                .map(value -> value.trim().toLowerCase()))
                .containsExactlyInAnyOrder("origin", "access-control-request-method",
                        "access-control-request-headers", "accept-encoding");
        assertThat(response.headers().firstValue("Access-Control-Expose-Headers").orElseThrow())
                .contains("X-Correlation-Id", "Retry-After", "Idempotency-Replayed");
    }

    @Test
    void unknownKeysAre401EvenAfterTheJwksRefreshLimit() {
        assertThat(get("/api/v1/users/me", bearer(Tokens.user())).statusCode()).isEqualTo(200);
        for (int i = 0; i < 6; i++) {
            assertThat(get("/api/v1/users/me", bearer(Tokens.unknownKey())).statusCode()).isEqualTo(401);
        }
        assertThat(get("/api/v1/users/me", bearer(Tokens.user())).statusCode()).isEqualTo(200);
    }
}

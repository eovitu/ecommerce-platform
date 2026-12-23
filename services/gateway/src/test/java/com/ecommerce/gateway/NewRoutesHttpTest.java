package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NewRoutesHttpTest extends GatewayHttpTest {

    @Test
    void mediaIsPublicAndKeepsTheCacheHeadersOfTheCatalog() {
        CATALOG.behaviour = hit -> StubService.Reply.of(200)
                .with("Cache-Control", "public, max-age=31536000, immutable")
                .with("X-Content-Type-Options", "nosniff");

        var response = get("/api/v1/media/abc-800.jpg");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().allValues("Cache-Control"))
                .containsExactly("public, max-age=31536000, immutable");
        assertThat(response.headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
        assertThat(send("HEAD", "/api/v1/media/abc-800.jpg", null).statusCode()).isEqualTo(200);
        assertThat(CATALOG.hits).extracting(StubService.Hit::path).containsOnly("/api/v1/media/abc-800.jpg");
    }

    @Test
    void writingToMediaNeedsAToken() {
        assertThat(send("POST", "/api/v1/media/abc-800.jpg", "x").statusCode()).isEqualTo(401);
        assertThat(CATALOG.hits).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/reviews/featured?limit=6", "/api/v1/products/1/reviews"})
    void reviewsArePublicToReadAndGoToTheCatalog(String path) {
        assertThat(get(path).statusCode()).isEqualTo(200);
        assertThat(send("POST", path, "{}").statusCode()).isEqualTo(401);
        assertThat(CATALOG.hits).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/admin/users", "/api/v1/admin/users?q=a"})
    void usersGoToIdentityOnlyForAdmins(String path) {
        assertThat(get(path).statusCode()).isEqualTo(401);
        assertThat(get(path, bearer(Tokens.user())).statusCode()).isEqualTo(403);
        assertThat(get(path, bearer(Tokens.admin())).statusCode()).isEqualTo(200);
        assertThat(IDENTITY.hits).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/admin/sales?from=2026-01-01", "/api/v1/admin/stock/1/replenishments"})
    void salesAndStockHistoryGoToOrder(String path) {
        assertThat(get(path, bearer(Tokens.user())).statusCode()).isEqualTo(403);
        assertThat(get(path, bearer(Tokens.admin())).statusCode()).isEqualTo(200);
        assertThat(ORDER.hits).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/swagger-ui.html", "/swagger-ui/init.js", "/v3/api-docs/catalog"})
    void swaggerIsOffByDefault(String path) {
        assertThat(get(path).statusCode()).isEqualTo(404);
        assertThat(CATALOG.hits).isEmpty();
    }
}

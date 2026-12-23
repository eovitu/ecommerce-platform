package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.ecommerce.platform.test.TestTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class StockHttpTest extends IntegrationTest {

    @Test
    void publicAvailabilityHidesQuantities() {
        UUID many = product("10.00", 6);
        UUID few = product("10.00", 5);
        UUID one = product("10.00", 1);
        UUID none = product("10.00", 0);
        UUID unknown = UUID.randomUUID();

        Result result = send(get("/api/v1/stock?productIds=" + many + "," + few + "," + one + "," + none + ","
                + unknown));

        assertEquals(200, result.status(), result.body());
        List<String> statuses = new ArrayList<>();
        result.json().get("items").forEach(node -> statuses.add(node.get("status").asString()));
        assertEquals(List.of("IN_STOCK", "LOW_STOCK", "LOW_STOCK", "OUT_OF_STOCK", "OUT_OF_STOCK"), statuses);
        String tooMany = java.util.stream.Stream.generate(() -> UUID.randomUUID().toString()).limit(51)
                .collect(Collectors.joining(","));
        assertEquals(422, send(get("/api/v1/stock?productIds=" + tooMany)).status());
        assertEquals(422, send(get("/api/v1/stock?productIds=")).status());
        for (String blank : List.of(many + ",", "," + many, many + "&productIds=")) {
            Result refused = send(get("/api/v1/stock?productIds=" + blank));
            assertEquals(422, refused.status(), blank + " " + refused.body());
            assertEquals("VALIDATION_ERROR", refused.code());
        }
        assertEquals(400, send(get("/api/v1/stock?productIds=abc")).status());
        assertEquals(400, send(get("/api/v1/stock")).status());
    }

    @Test
    void replenishmentAddsStockAndRecordsWhoAndWhy() {
        UUID product = product("10.00", 5);
        place(UUID.randomUUID(), product, 3);

        Result result = replenish(product, "{\"quantity\":10,\"reason\":\"Compra do fornecedor\"}");

        assertEquals(200, result.status(), result.body());
        assertEquals(15, result.json().get("totalQuantity").asInt());
        assertEquals(3, result.json().get("reservedQuantity").asInt());
        assertEquals(12, result.json().get("availableQuantity").asInt());
        assertStock(product, 15, 3);
        assertEquals(1, count("stock_replenishment WHERE reason = 'Compra do fornecedor' AND quantity = 10"));
    }

    @Test
    void replenishmentCreatesTheRowOnlyForCatalogProducts() {
        UUID product = UUID.randomUUID();
        replica(product, "Novo", "10.00", "ACTIVE");
        String body = "{\"quantity\":4,\"reason\":\"Entrada\"}";

        Result unknown = replenish(UUID.randomUUID(), body);
        assertEquals(404, unknown.status());
        assertEquals("PRODUCT_NOT_FOUND", unknown.code());
        assertEquals(0, count("stock"));
        assertEquals(200, replenish(product, body).status());
        assertStock(product, 4, 0);
    }

    @Test
    void replenishmentRejectsBadInputAndOverflow() {
        UUID product = product("10.00", 5);
        for (String body : List.of("{\"quantity\":0,\"reason\":\"Entrada\"}",
                "{\"quantity\":-1,\"reason\":\"Entrada\"}", "{\"quantity\":1,\"reason\":\"ab\"}",
                "{\"quantity\":1,\"reason\":\"   \"}", "{\"quantity\":1,\"reason\":\"ab\\u0000c\"}", "{\"quantity\":1}",
                "{\"quantity\":2147483647,\"reason\":\"Entrada\"}")) {
            assertEquals(422, replenish(product, body).status(), body);
        }
        for (String quantity : List.of("1.9", "\"2\"")) {
            assertEquals(400,
                    replenish(product, "{\"quantity\":" + quantity + ",\"reason\":\"Entrada\"}").status());
        }
        assertStock(product, 5, 0);
        assertEquals(0, count("stock_replenishment"));
    }

    @Test
    void repeatingAReplenishmentAddsOnceAndReplaysTheFirstResponse() {
        UUID product = product("10.00", 5);
        UUID admin = UUID.randomUUID();
        String key = key();
        String body = "{\"quantity\":10,\"reason\":\"Entrada\"}";
        Result first = replenish(admin, product, key, body);
        place(UUID.randomUUID(), product, 3);

        Result again = replenish(admin, product, key, body);
        Result otherQuantity = replenish(admin, product, key, "{\"quantity\":11,\"reason\":\"Entrada\"}");
        Result otherReason = replenish(admin, product, key, "{\"quantity\":10,\"reason\":\"Ajuste\"}");
        Result otherProduct = replenish(admin, product("10.00", 5), key, body);

        assertEquals(200, first.status(), first.body());
        assertNull(first.replayed());
        assertEquals(200, again.status());
        assertEquals("true", again.replayed());
        assertEquals(first.json(), again.json());
        for (Result conflict : List.of(otherQuantity, otherReason, otherProduct)) {
            assertEquals(409, conflict.status(), conflict.body());
            assertEquals("IDEMPOTENCY_KEY_REUSED", conflict.code());
        }
        assertStock(product, 15, 3);
        assertEquals(1, count("stock_replenishment"));
    }

    @Test
    void simultaneousRepetitionsAddOnce() {
        UUID product = product("10.00", 5);
        UUID admin = UUID.randomUUID();
        for (int round = 1; round <= 10; round++) {
            String key = key();
            Callable<Result> request = () -> replenish(admin, product, key, "{\"quantity\":2,\"reason\":\"Entrada\"}");

            List<Result> results = together(List.of(request, request));

            assertTrue(results.stream().allMatch(r -> r.status() == 200), results.toString());
            assertEquals(1, results.stream().filter(r -> "true".equals(r.replayed())).count());
            assertEquals(results.get(0).json(), results.get(1).json());
            assertStock(product, 5 + 2 * round, 0);
            assertEquals(round, count("stock_replenishment"));
        }
    }

    @Test
    void replenishmentRequiresAWellFormedIdempotencyKey() {
        UUID product = product("10.00", 5);
        String body = "{\"quantity\":1,\"reason\":\"Entrada\"}";

        Result missing = send(asAdmin(post("/api/v1/admin/stock/" + product + "/replenishments"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
        Result malformed = replenish(UUID.randomUUID(), product, "short", body);

        for (Result result : List.of(missing, malformed)) {
            assertEquals(400, result.status(), result.body());
            assertEquals("IDEMPOTENCY_KEY_REQUIRED", result.code());
        }
        assertStock(product, 5, 0);
        assertEquals(0, count("stock_replenishment"));
    }

    private Result replenish(UUID admin, UUID product, String key, String body) {
        return send(post("/api/v1/admin/stock/" + product + "/replenishments")
                .header("Authorization", "Bearer " + TestTokens.admin(admin)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void adminListsStockByPages() {
        for (int index = 0; index < 3; index++) {
            product("10.00", 5);
        }

        var first = send(asAdmin(get("/api/v1/admin/stock?limit=2"))).json();
        var second = send(asAdmin(get("/api/v1/admin/stock?limit=2&cursor=" + first.get("nextCursor").asString())))
                .json();

        assertEquals(2, first.get("items").size());
        assertEquals(1, second.get("items").size());
        assertTrue(second.get("nextCursor").isNull());
    }

    @Test
    void adminFiltersOrdersByStatusAndPeriod() {
        UUID product = product("10.00", 5);
        UUID order = place(UUID.randomUUID(), product, 1);
        place(UUID.randomUUID(), product, 1);
        expireIn(order, "-1 second");
        expiration.expireDue();

        assertEquals(2, adminOrders("").size());
        var cancelled = adminOrders("?status=CANCELADO");
        assertEquals(1, cancelled.size());
        assertEquals(order.toString(), cancelled.get(0).get("id").asString());
        assertEquals(0, adminOrders("?to=2000-01-01T00:00:00Z").size());
        assertEquals(2, adminOrders("?from=2000-01-01T00:00:00Z").size());
        assertEquals(200, send(asAdmin(get("/api/v1/admin/orders/" + order))).status());
        assertEquals(400, send(asAdmin(get("/api/v1/admin/orders?status=XYZ"))).status());
        assertEquals(422, send(asAdmin(get("/api/v1/admin/orders?from=-1000000-01-01T00:00:00Z"))).status());
    }

    private tools.jackson.databind.JsonNode adminOrders(String query) {
        Result result = send(asAdmin(get("/api/v1/admin/orders" + query)));
        assertEquals(200, result.status(), result.body());
        return result.json().get("items");
    }

    private Result replenish(UUID product, String body) {
        return send(asAdmin(post("/api/v1/admin/stock/" + product + "/replenishments"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}

package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;

class CheckoutHttpTest extends IntegrationTest {

    private final UUID user = UUID.randomUUID();

    @Test
    void createsTheOrderReservingStockForFifteenMinutes() {
        UUID keyboard = product("349.90", 5);
        UUID mouse = product("189.90", 5);

        Result result = checkout(user, key(),
                cart(item(keyboard, 2, "349.90"), item(mouse, 1, "189.9"), item(keyboard, 1, "349.90")));

        assertEquals(201, result.status(), result.body());
        var body = result.json();
        assertEquals("AGUARDANDO_PAGAMENTO", body.get("status").asString());
        assertTrue(body.get("total").isString());
        assertEquals("1239.60", body.get("total").asString());
        assertEquals(2, body.get("items").size());
        assertTrue(body.get("items").get(0).get("unitPrice").isString());
        assertEquals("PENDENTE", body.get("payment").get("status").asString());
        assertTrue(body.get("payment").get("lastAttempt").isNull());
        Instant serverTime = Instant.parse(body.get("serverTime").asString());
        assertEquals(Duration.ofMinutes(15),
                Duration.between(serverTime, Instant.parse(body.get("expiresAt").asString())));
        assertEquals(serverTime, Instant.parse(body.get("createdAt").asString()));
        assertStock(keyboard, 5, 3);
        assertStock(mouse, 5, 1);
        assertOrder(UUID.fromString(body.get("id").asString()), "AGUARDANDO_PAGAMENTO", "PENDENTE", "ATIVA");
        assertEquals(2, count("stock_reservation"));
    }

    @Test
    void replaysTheStoredResponseAndRejectsAnotherBody() {
        UUID product = product("10.00", 5);
        String key = key();
        Result first = checkout(user, key, cart(item(product, 1, "10.00")));
        db.sql("DELETE FROM product_replica").update();

        Result again = checkout(user, key, cart(item(product, 1, "10")));
        Result other = checkout(user, key, cart(item(product, 2, "10.00")));

        assertEquals(201, again.status());
        assertEquals(withoutServerTime(first), withoutServerTime(again));
        assertNull(first.replayed());
        assertEquals("true", again.replayed());
        assertEquals(409, other.status());
        assertEquals("IDEMPOTENCY_KEY_REUSED", other.code());
        assertEquals(1, count("orders"));
        assertStock(product, 5, 1);
    }

    @Test
    void replayCarriesTheCurrentServerTime() {
        UUID product = product("10.00", 5);
        String key = key();
        String body = cart(item(product, 1, "10.00"));
        Result first = checkout(user, key, body);
        db.sql("""
                UPDATE idempotency_key
                SET response_body = jsonb_set(response_body, '{serverTime}', '"2000-01-01T00:00:00Z"')
                """).update();
        Instant before = databaseClock();

        Result again = checkout(user, key, body);

        Instant serverTime = Instant.parse(again.json().get("serverTime").asString());
        assertTrue(!serverTime.isBefore(before) && !serverTime.isAfter(databaseClock()), again.body());
        assertEquals("true", again.replayed());
        assertEquals(201, again.status());
        assertEquals(withoutServerTime(first), withoutServerTime(again));
    }

    private Instant databaseClock() {
        return db.sql("SELECT clock_timestamp()").query(java.time.OffsetDateTime.class).single().toInstant();
    }

    private static tools.jackson.databind.JsonNode withoutServerTime(Result result) {
        var body = (tools.jackson.databind.node.ObjectNode) result.json();
        body.remove("serverTime");
        return body;
    }

    @Test
    void tooManyItemsAreRefusedBeforeCheckingEachOne() {
        Result result = checkout(user, key(), cart(java.util.Collections.nCopies(5_000, "{}").toArray(String[]::new)));

        assertEquals(400, result.status());
        assertEquals("MALFORMED_REQUEST", result.code());
        assertNull(result.json().get("errors"));
        assertEquals(3, checkout(user, key(), cart("{}")).json().get("errors").size());
    }

    @Test
    void sameKeyFromAnotherUserIsAnotherOrder() {
        UUID product = product("10.00", 5);
        String key = key();

        assertEquals(201, checkout(user, key, cart(item(product, 1, "10.00"))).status());
        assertEquals(201, checkout(UUID.randomUUID(), key, cart(item(product, 1, "10.00"))).status());

        assertEquals(2, count("orders"));
    }

    @Test
    void keyExpiresAfterTwentyFourHours() {
        UUID product = product("10.00", 5);
        String key = key();
        checkout(user, key, cart(item(product, 1, "10.00")));
        db.sql("UPDATE idempotency_key SET created_at = now() - interval '25 hours'").update();

        Result later = checkout(user, key, cart(item(product, 2, "10.00")));

        assertEquals(201, later.status(), later.body());
        assertEquals(2, count("orders"));
    }

    @Test
    void requiresAWellFormedIdempotencyKey() {
        UUID product = product("10.00", 5);
        for (String bad : new String[] {"short", "with space 123", "a".repeat(129)}) {
            Result result = checkout(user, bad, cart(item(product, 1, "10.00")));
            assertEquals(400, result.status());
            assertEquals("IDEMPOTENCY_KEY_REQUIRED", result.code());
        }
        Result missing = send(as(post("/api/v1/orders"), user).contentType(MediaType.APPLICATION_JSON)
                .content(cart(item(product, 1, "10.00"))));
        assertEquals("IDEMPOTENCY_KEY_REQUIRED", missing.code());
        assertEquals(0, count("orders"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.9", "1.0", "\"2\"", "true", "99999999999"})
    void quantityMustBeAJsonInteger(String quantity) {
        UUID product = product("10.00", 5);

        Result result = checkout(user, key(), cart(item(product, quantity, "10.00")));

        assertEquals(400, result.status(), result.body());
        assertStock(product, 5, 0);
        assertEquals(0, count("orders"));
    }

    @Test
    void validatesQuantitiesPricesAndItems() {
        UUID product = product("10.00", 100);
        List<String> many = new ArrayList<>();
        for (int index = 0; index < 21; index++) {
            many.add(item(UUID.randomUUID(), 1, "10.00"));
        }
        List<String> bodies = List.of(
                cart(), "{}", "{\"items\":[null]}",
                cart(item(product, 0, "10.00")),
                cart(item(product, -1, "10.00")),
                cart(item(product, 11, "10.00")),
                cart(item(product, 6, "10.00"), item(product, 5, "10.00")),
                cart(item(product, Integer.MAX_VALUE, "10.00"), item(product, 1, "10.00")),
                cart(item(product, 1, "10.001")),
                cart(item(product, 1, "-10.00")),
                cart(item(product, 1, "1e1")),
                cart(many.toArray(String[]::new)));

        for (String body : bodies) {
            Result result = checkout(user, key(), body);
            assertEquals(422, result.status(), body + " " + result.body());
        }
        Result numericPrice = checkout(user, key(),
                "{\"items\":[{\"productId\":\"" + product + "\",\"quantity\":1,\"expectedUnitPrice\":10.0}]}");
        assertEquals(400, numericPrice.status());
        assertEquals(400, checkout(user, key(), "{").status());
        assertEquals(0, count("orders"));
        assertEquals(0, count("idempotency_key"));
        assertStock(product, 100, 0);
    }

    @Test
    void refusesUnknownAndArchivedProducts() {
        UUID archived = product("10.00", 5);
        replica(archived, "Arquivado", "10.00", "ARCHIVED");

        for (UUID id : new UUID[] {archived, UUID.randomUUID()}) {
            Result result = checkout(user, key(), cart(item(id, 1, "10.00")));
            assertEquals(422, result.status());
            assertEquals("PRODUCT_UNAVAILABLE", result.code());
            var error = result.json().get("errors").get(0);
            assertEquals("items[0].productId", error.get("field").asString());
            assertEquals(id.toString(), error.get("productId").asString());
            assertNull(error.get("currentPrice"));
        }
        assertEquals(0, count("orders"));
        assertEquals(0, count("idempotency_key"));
    }

    @Test
    void priceChangeCarriesTheCurrentPriceAndTheKeyCanBeReused() {
        UUID product = product("12.50", 5);
        String key = key();

        Result stale = checkout(user, key, cart(item(product, 1, "10.00")));

        assertEquals(409, stale.status());
        assertEquals("PRICE_CHANGED", stale.code());
        assertEquals("items[0].expectedUnitPrice", stale.json().get("errors").get(0).get("field").asString());
        assertEquals(product.toString(), stale.json().get("errors").get(0).get("productId").asString());
        assertTrue(stale.json().get("errors").get(0).get("currentPrice").isString());
        assertEquals("12.50", stale.json().get("errors").get(0).get("currentPrice").asString());
        assertTrue(stale.json().get("errors").get(0).get("message").asString().contains("12.50"));
        assertEquals(0, count("idempotency_key"));
        assertEquals(201, checkout(user, key, cart(item(product, 1, "12.50"))).status());
    }

    @Test
    void outOfStockStoresNothingAndTheSameKeyCanBeRetried() {
        UUID plenty = product("10.00", 5);
        UUID scarce = product("20.00", 1);
        String key = key();
        String body = cart(item(plenty, 1, "10.00"), item(scarce, 2, "20.00"));

        Result result = checkout(user, key, body);

        assertEquals(409, result.status());
        assertEquals("OUT_OF_STOCK", result.code());
        assertEquals("items[1].quantity", result.json().get("errors").get(0).get("field").asString());
        assertEquals("Disponível: 1", result.json().get("errors").get(0).get("message").asString());
        assertEquals(scarce.toString(), result.json().get("errors").get(0).get("productId").asString());
        assertNull(result.json().get("errors").get(0).get("currentPrice"));
        assertStock(plenty, 5, 0);
        assertStock(scarce, 1, 0);
        for (String table : List.of("orders", "order_item", "payment", "stock_reservation", "idempotency_key")) {
            assertEquals(0, count(table), table);
        }
        db.sql("UPDATE stock SET total_quantity = 2 WHERE product_id = :id").param("id", scarce).update();
        assertEquals(201, checkout(user, key, body).status());
    }

    @Test
    void productWithoutStockRowIsOutOfStock() {
        UUID product = UUID.randomUUID();
        replica(product, "Sem estoque", "10.00", "ACTIVE");

        assertEquals("OUT_OF_STOCK", checkout(user, key(), cart(item(product, 1, "10.00"))).code());
    }

    @Test
    void rollbackAfterTheStockUpdateLeavesNothingBehind() {
        UUID product = product("10.00", 5);
        String key = key();
        db.sql("ALTER TABLE stock_reservation ADD CONSTRAINT chk_test_reject CHECK (quantity > 1)").update();
        try {
            Result result = checkout(user, key, cart(item(product, 1, "10.00")));
            assertEquals(503, result.status(), result.body());
        } finally {
            db.sql("ALTER TABLE stock_reservation DROP CONSTRAINT chk_test_reject").update();
        }

        assertStock(product, 5, 0);
        for (String table : List.of("orders", "order_item", "payment", "stock_reservation", "idempotency_key",
                "checkout_guard", "outbox_event")) {
            assertEquals(0, count(table), table);
        }
        assertEquals(201, checkout(user, key, cart(item(product, 1, "10.00"))).status());
    }

    @Test
    void activeOrderLimitIgnoresExpiredOrders() {
        UUID product = product("10.00", 20);
        List<UUID> placed = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            placed.add(place(user, product, 1));
        }

        Result sixth = checkout(user, key(), cart(item(product, 1, "10.00")));
        assertEquals(409, sixth.status());
        assertEquals("ORDER_LIMIT_EXCEEDED", sixth.code());

        expireIn(placed.getFirst(), "-1 second");
        place(user, product, 1);
        assertEquals(6, count("orders"));
    }

    @Test
    void anotherUsersOrderDoesNotExistForReadingOrPaying() {
        UUID order = place(user, product("10.00", 5), 1);
        UUID intruder = UUID.randomUUID();

        Result read = order(intruder, order);
        Result paid = pay(intruder, order, key(), "APROVAR");

        assertEquals(404, read.status());
        assertEquals(404, paid.status());
        assertEquals(read.code(), order(intruder, UUID.randomUUID()).code());
        assertEquals(0, count("payment_attempt"));
        assertEquals(1, count("idempotency_key"));
        assertEquals(0, send(as(get("/api/v1/orders"), intruder)).json().get("items").size());
        assertEquals(200, order(user, order).status());
    }

    @Test
    void anonymousCallersAreRejectedAndAdminRoutesNeedTheRole() {
        UUID order = place(user, product("10.00", 5), 1);
        assertEquals(401, send(get("/api/v1/orders")).status());
        assertEquals(401, send(post("/api/v1/orders")).status());
        assertEquals(401, send(get("/api/v1/orders/" + order)).status());
        for (var request : List.of(get("/api/v1/admin/orders"), get("/api/v1/admin/orders/" + order),
                post("/api/v1/admin/orders/" + order + "/ship"),
                post("/api/v1/admin/orders/" + order + "/refund"), get("/api/v1/admin/stock"),
                post("/api/v1/admin/stock/" + UUID.randomUUID() + "/replenishments"))) {
            assertEquals(403, send(as(request, user)).status());
        }
    }

    @Test
    void listsOwnOrdersNewestFirstWithCursor() {
        UUID product = product("10.00", 20);
        List<String> placed = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            placed.addFirst(place(user, product, 1).toString());
        }
        place(UUID.randomUUID(), product, 1);

        var first = send(as(get("/api/v1/orders?limit=2"), user)).json();
        var second = send(as(get("/api/v1/orders?limit=2&cursor=" + first.get("nextCursor").asString()), user))
                .json();

        List<String> seen = new ArrayList<>();
        first.get("items").forEach(node -> seen.add(node.get("id").asString()));
        second.get("items").forEach(node -> seen.add(node.get("id").asString()));
        assertEquals(placed, seen);
        assertTrue(second.get("nextCursor").isNull());
        assertNotNull(first.get("items").get(0).get("items").get(0));
        assertEquals(422, send(as(get("/api/v1/orders?cursor=abc"), user)).status());
        assertEquals(422, send(as(get("/api/v1/orders?limit=101"), user)).status());
        assertEquals(400, send(as(get("/api/v1/orders/not-a-uuid"), user)).status());
    }
}

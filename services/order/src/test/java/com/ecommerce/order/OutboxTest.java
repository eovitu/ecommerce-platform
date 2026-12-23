package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.ecommerce.platform.test.EventContract;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

class OutboxTest extends IntegrationTest {

    private final UUID user = UUID.randomUUID();

    @Autowired
    private ApplicationContext context;

    private record Row(UUID id, String aggregateType, String aggregateId, String type, String payload) {
    }

    @Test
    void theOrderWorkersStayOffEvenWithSchedulingEnabledByTheEventLibrary() {
        assertThrows(NoSuchBeanDefinitionException.class, () -> context.getBean(Schedulers.class));
    }

    @Test
    void checkoutWritesOrderCreatedAndOneEventForEachProductThatRanOut() throws Exception {
        UUID scarce = product("10.00", 1);
        UUID plenty = product("189.90", 5);

        Result result = checkout(user, key(), cart(item(scarce, 1, "10.00"), item(plenty, 2, "189.90")));
        UUID order = UUID.fromString(result.json().get("id").asString());

        assertEquals(List.of("order.created:0"), events(order));
        assertEquals(List.of("false:1"), events(scarce));
        assertEquals(List.of(), events(plenty));
        assertEquals(1, stockVersion(plenty));
        JsonNode data = event(order, "order.created").get("data");
        assertEquals(user.toString(), data.get("userId").asString());
        assertEquals("AGUARDANDO_PAGAMENTO", data.get("status").asString());
        assertEquals("389.80", data.get("total").asString());
        assertEquals(2, data.get("items").size());
        for (JsonNode item : data.get("items")) {
            boolean first = item.get("productId").asString().equals(scarce.toString());
            assertEquals("Produto " + (first ? scarce : plenty), item.get("name").asString());
            assertEquals(first ? 1 : 2, item.get("quantity").asInt());
            assertEquals(first ? "10.00" : "189.90", item.get("unitPrice").asString());
        }
        assertEveryRowFollowsItsContract();
    }

    @Test
    void failedOrReplayedCheckoutWritesNothing() {
        UUID last = product("10.00", 1);
        UUID missing = product("20.00", 0);
        String key = key();
        String body = cart(item(last, 1, "10.00"));

        assertEquals("PRICE_CHANGED", checkout(user, key(), cart(item(last, 1, "9.00"))).code());
        assertEquals("OUT_OF_STOCK",
                checkout(user, key(), cart(item(last, 1, "10.00"), item(missing, 1, "20.00"))).code());
        assertEquals("PRODUCT_UNAVAILABLE",
                checkout(user, key(), cart(item(UUID.randomUUID(), 1, "10.00"))).code());
        assertEquals(0, count("outbox_event"));

        assertEquals(201, checkout(user, key, body).status());
        assertEquals("true", checkout(user, key, body).replayed());

        assertEquals(2, count("outbox_event"));
    }

    @Test
    void confirmedSaleWritesOrderPaidOnceAndNoAvailabilityChange() throws Exception {
        UUID product = product("10.00", 1);
        UUID order = place(user, product, 1);
        UUID attempt = attempt(user, order, "APROVAR");
        makeDue(attempt);

        settlement.settleDue();
        settlement.settle(attempt, order);

        assertEquals(List.of("order.created:0", "order.paid:1"), events(order));
        assertEquals(List.of("false:1"), events(product));
        assertEquals(2, stockVersion(product));
        assertEquals("PAGO", event(order, "order.paid").get("data").get("status").asString());
        assertEveryRowFollowsItsContract();
    }

    @Test
    void refusedPaymentWritesNothing() {
        UUID order = place(user, product("10.00", 5), 1);
        makeDue(attempt(user, order, "RECUSAR"));

        settlement.settleDue();

        assertEquals(1, count("outbox_event"));
    }

    @Test
    void expirationWritesOrderCancelledAndTheReturnOfAvailabilityOnce() throws Exception {
        UUID product = product("10.00", 2);
        UUID plenty = product("10.00", 5);
        UUID order = UUID.fromString(checkout(user, key(),
                cart(item(product, 2, "10.00"), item(plenty, 1, "10.00"))).json().get("id").asString());
        expireIn(order, "-1 second");

        expiration.expireDue();
        expiration.expireDue();
        expiration.expire(order);

        assertEquals(List.of("order.created:0", "order.cancelled:1"), events(order));
        assertEquals(List.of("false:1", "true:2"), events(product));
        assertEquals(List.of(), events(plenty));
        assertEquals(2, stockVersion(plenty));
        assertEveryRowFollowsItsContract();
    }

    @Test
    void latePaymentWritesPaymentLateAndRefundWritesRefunded() throws Exception {
        UUID product = product("10.00", 1);
        UUID order = place(user, product, 1);
        UUID attempt = attempt(user, order, "ATRASAR");
        expireIn(order, "-10 seconds");
        makeDue(attempt);
        settlement.settleDue();

        assertEquals(List.of("order.created:0", "order.payment_late:1"), events(order));
        assertEquals(List.of("false:1", "true:2"), events(product));

        assertEquals(200, admin(order, "refund"));
        assertEquals(409, admin(order, "refund"));

        assertEquals(List.of("order.created:0", "order.payment_late:1", "order.refunded:2"), events(order));
        assertEveryRowFollowsItsContract();
    }

    @Test
    void latePaymentAfterCancellationKeepsOneEventOfEach() {
        UUID product = product("10.00", 1);
        UUID order = place(user, product, 1);
        UUID attempt = attempt(user, order, "ATRASAR");
        expireIn(order, "-10 seconds");
        expiration.expireDue();
        makeDue(attempt);

        settlement.settleDue();

        assertEquals(List.of("order.created:0", "order.cancelled:1", "order.payment_late:2"), events(order));
        assertEquals(List.of("false:1", "true:2"), events(product));
    }

    @Test
    void shippingAndDeliveryWriteNoEvent() {
        UUID order = place(user, product("10.00", 5), 1);
        makeDue(attempt(user, order, "APROVAR"));
        settlement.settleDue();

        assertEquals(200, admin(order, "ship"));
        assertEquals(200, admin(order, "deliver"));

        assertEquals(2, count("outbox_event"));
    }

    @Test
    void replenishmentWritesOnlyWhenTheRowIsCreatedOrAvailabilityReturns() throws Exception {
        UUID created = UUID.randomUUID();
        replica(created, "Novo", "10.00", "ACTIVE");
        UUID empty = product("10.00", 0);
        UUID stocked = product("10.00", 3);

        replenish(created);
        replenish(created);
        replenish(empty);
        replenish(stocked);

        assertEquals(List.of("true:0"), events(created));
        assertEquals(1, stockVersion(created));
        assertEquals(List.of("true:1"), events(empty));
        assertEquals(List.of(), events(stocked));
        assertEquals(1, stockVersion(stocked));
        assertEveryRowFollowsItsContract();
    }

    @Test
    void noChangeIsCommittedWhenItsEventCannotBeWritten() {
        UUID product = product("10.00", 3);
        UUID order = place(user, product, 1);
        UUID attempt = attempt(user, order, "APROVAR");
        String before = state();
        db.sql("ALTER TABLE outbox_event ADD CONSTRAINT chk_test_reject CHECK (false) NOT VALID").update();
        try {
            assertEquals(503, checkout(user, key(), cart(item(product, 2, "10.00"))).status());
            assertEquals(503, send(asAdmin(post("/api/v1/admin/stock/" + product(UUID.randomUUID(), "1.00", 0)
                    + "/replenishments")).header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"quantity\":1,\"reason\":\"Entrada\"}")).status());
            makeDue(attempt);
            assertEquals(0, settlement.settleDue());
            expireIn(order, "-1 second");
            assertEquals(0, expiration.expireDue());
        } finally {
            db.sql("ALTER TABLE outbox_event DROP CONSTRAINT chk_test_reject").update();
        }

        assertStock(product, 3, 1);
        assertOrder(order, "AGUARDANDO_PAGAMENTO", "PENDENTE", "ATIVA");
        assertEquals(before, state());
    }

    private String state() {
        return db.sql("""
                SELECT (SELECT count(*) FROM orders) || ' ' || (SELECT count(*) FROM stock_replenishment) || ' '
                       || (SELECT count(*) FROM outbox_event) || ' ' || (SELECT sum(version) FROM stock)
                """).query(String.class).single();
    }

    private int admin(UUID order, String action) {
        return send(asAdmin(post("/api/v1/admin/orders/" + order + "/" + action))).status();
    }

    private void replenish(UUID product) {
        Result result = send(asAdmin(post("/api/v1/admin/stock/" + product + "/replenishments"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":2,\"reason\":\"Entrada\"}"));
        assertEquals(200, result.status(), result.body());
    }

    private JsonNode event(UUID aggregate, String type) {
        return JSON.readTree(db.sql("SELECT payload::text FROM outbox_event WHERE aggregateid = :id AND type = :type")
                .param("id", aggregate.toString()).param("type", type).query(String.class).single());
    }

    private void assertEveryRowFollowsItsContract() throws Exception {
        List<Row> rows = db.sql("SELECT id, aggregatetype, aggregateid, type, payload::text AS body FROM outbox_event")
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("aggregatetype"),
                        rs.getString("aggregateid"), rs.getString("type"), rs.getString("body")))
                .list();
        for (Row row : rows) {
            EventContract.verify(row.type(), row.payload());
            JsonNode payload = JSON.readTree(row.payload());
            assertEquals(row.id().toString(), payload.get("eventId").asString());
            assertEquals(row.type(), payload.get("eventType").asString());
            assertEquals(row.aggregateId(), payload.get("aggregateId").asString());
            assertEquals(row.type().startsWith("stock.") ? "order.stock" : "order.order", row.aggregateType());
        }
    }
}

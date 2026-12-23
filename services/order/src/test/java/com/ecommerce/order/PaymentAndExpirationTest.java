package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

class PaymentAndExpirationTest extends IntegrationTest {

    private final UUID user = UUID.randomUUID();

    @Autowired
    private DataSource dataSource;

    @Test
    void paymentRequestIsAcceptedAndWaitsForTheSimulatorDelay() {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 2);
        String key = key();

        Result accepted = pay(user, order, key, "APROVAR");
        Result again = pay(user, order, key, "APROVAR");

        assertEquals(202, accepted.status(), accepted.body());
        assertEquals("PENDENTE", accepted.json().get("status").asString());
        assertEquals(202, again.status());
        assertEquals("true", again.replayed());
        assertEquals(accepted.body(), again.body());
        assertEquals("IDEMPOTENCY_KEY_REUSED", pay(user, order, key, "RECUSAR").code());
        assertEquals("PAYMENT_IN_PROGRESS", pay(user, order, key(), "APROVAR").code());
        assertEquals(2.0, db.sql("SELECT extract(epoch FROM process_after - created_at) FROM payment_attempt")
                .query(Double.class).single());
        assertEquals(0, settlement.settleDue());
        assertStock(product, 5, 2);
        assertEquals("PENDENTE",
                order(user, order).json().get("payment").get("lastAttempt").get("status").asString());
    }

    @Test
    void approvalConsumesTheReservationExactlyOnce() {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 2);
        UUID attempt = attempt(user, order, "APROVAR");
        makeDue(attempt);

        assertEquals(1, settlement.settleDue());
        assertEquals(0, settlement.settleDue());
        assertFalse(settlement.settle(attempt, order));

        assertOrder(order, "PAGO", "CONFIRMADO", "CONSUMIDA");
        assertStock(product, 3, 0);
        var lastAttempt = order(user, order).json().get("payment").get("lastAttempt");
        assertEquals("APROVADA", lastAttempt.get("status").asString());
        assertFalse(lastAttempt.get("processedAt").isNull());
        assertEquals("INVALID_ORDER_STATE", pay(user, order, key(), "APROVAR").code());
        expireIn(order, "-1 second");
        assertEquals(0, expiration.expireDue());
        assertFalse(expiration.expire(order));
        assertStock(product, 3, 0);
    }

    @Test
    void refusalLeavesTheOrderOpenForAnotherAttempt() {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 1);
        makeDue(attempt(user, order, "RECUSAR"));

        assertEquals(1, settlement.settleDue());

        assertOrder(order, "AGUARDANDO_PAGAMENTO", "PENDENTE", "ATIVA");
        assertStock(product, 5, 1);
        assertEquals("RECUSADA",
                order(user, order).json().get("payment").get("lastAttempt").get("status").asString());
        attempt(user, order, "APROVAR");
    }

    @Test
    void delayedScenarioIsScheduledFiveSecondsAfterExpiry() {
        UUID order = place(user, product("10.00", 5), 1);
        attempt(user, order, "ATRASAR");

        assertEquals(5.0, db.sql("""
                SELECT extract(epoch FROM a.process_after - o.expires_at)
                FROM payment_attempt a JOIN orders o ON o.id = a.order_id
                """).query(Double.class).single());
    }

    @Test
    void latePaymentBeforeTheWorkerReleasesTheReservationAndAsksForReconciliation() {
        UUID product = product("10.00", 1);
        UUID order = place(user, product, 1);
        UUID attempt = attempt(user, order, "ATRASAR");
        expireIn(order, "-10 seconds");
        makeDue(attempt);

        assertEquals(1, settlement.settleDue());

        assertOrder(order, "RECONCILIACAO_PENDENTE", "RECONCILIACAO_PENDENTE", "EXPIRADA");
        assertStock(product, 1, 0);
        assertEquals(0, expiration.expireDue());
        assertStock(product, 1, 0);
    }

    @Test
    void latePaymentAfterTheWorkerDoesNotTouchStockAgain() {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 2);
        place(UUID.randomUUID(), product, 3);
        UUID attempt = attempt(user, order, "ATRASAR");
        expireIn(order, "-10 seconds");
        assertEquals(1, expiration.expireDue());
        assertStock(product, 5, 3);
        makeDue(attempt);

        assertEquals(1, settlement.settleDue());

        assertOrder(order, "RECONCILIACAO_PENDENTE", "RECONCILIACAO_PENDENTE", "EXPIRADA");
        assertStock(product, 5, 3);
    }

    @Test
    void expirationReleasesStockAndCancelsOnlyWhatIsDue() {
        UUID product = product("10.00", 5);
        UUID due = place(user, product, 2);
        UUID open = place(user, product, 1);

        assertFalse(expiration.expire(due));
        expireIn(due, "-1 second");
        assertEquals(1, expiration.expireDue());
        assertEquals(0, expiration.expireDue());

        assertOrder(due, "CANCELADO", "CANCELADO", "EXPIRADA");
        assertOrder(open, "AGUARDANDO_PAGAMENTO", "PENDENTE", "ATIVA");
        assertStock(product, 5, 1);
        assertEquals("INVALID_ORDER_STATE", pay(user, due, key(), "APROVAR").code());
    }

    @Test
    void manyReservationsExpiringTogetherReturnInOneRun() {
        UUID product = product("10.00", 250);
        for (int buyer = 0; buyer < 250; buyer++) {
            place(UUID.randomUUID(), product, 1);
        }
        db.sql("UPDATE orders SET expires_at = now() - interval '1 second'").update();

        assertEquals(250, expiration.expireDue());

        assertStock(product, 250, 0);
    }

    @Test
    void expiredOrderCannotBePaidEvenBeforeTheWorkerRuns() {
        UUID order = place(user, product("10.00", 5), 1);
        expireIn(order, "-1 second");

        assertEquals("INVALID_ORDER_STATE", pay(user, order, key(), "APROVAR").code());
        assertEquals(0, count("payment_attempt"));
    }

    @Test
    void failureOnOneOrderDoesNotStopTheBatch() {
        UUID product = product("10.00", 10);
        UUID broken = place(user, product, 3);
        UUID healthy = place(user, product, 2);
        expireIn(broken, "-2 seconds");
        expireIn(healthy, "-1 second");
        db.sql("ALTER TABLE orders ADD CONSTRAINT chk_test_reject CHECK (status <> 'CANCELADO' OR total <> 30)")
                .update();
        try {
            assertEquals(1, expiration.expireDue());
        } finally {
            db.sql("ALTER TABLE orders DROP CONSTRAINT chk_test_reject").update();
        }

        assertOrder(broken, "AGUARDANDO_PAGAMENTO", "PENDENTE", "ATIVA");
        assertOrder(healthy, "CANCELADO", "CANCELADO", "EXPIRADA");
        assertStock(product, 10, 3);
    }

    @Test
    void workersSkipAnOrderClaimedByAnotherInstance() throws Exception {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 1);
        UUID attempt = attempt(user, order, "APROVAR");
        makeDue(attempt);
        expireIn(order, "-1 second");
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection
                    .prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                statement.setString(1, order.toString());
                statement.execute();
            }
            assertEquals(0, expiration.expireDue());
            assertEquals(0, settlement.settleDue());
            assertOrder(order, "AGUARDANDO_PAGAMENTO", "PENDENTE", "ATIVA");
            assertStock(product, 5, 1);
            connection.rollback();
        }
        assertEquals(1, expiration.expireDue());
        assertStock(product, 5, 0);
    }

    @Test
    void unknownAttemptChangesNothing() {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 1);

        assertFalse(settlement.settle(UUID.randomUUID(), order));

        assertOrder(order, "AGUARDANDO_PAGAMENTO", "PENDENTE", "ATIVA");
        assertStock(product, 5, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PAGO", "ENVIADO", "ENTREGUE", "RECONCILIACAO_PENDENTE", "REEMBOLSADO"})
    void anotherApprovalDoesNotReprocessASettledOrder(String status) {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 2);
        UUID attempt = attempt(user, order, "APROVAR");
        makeDue(attempt);
        if (status.equals("RECONCILIACAO_PENDENTE") || status.equals("REEMBOLSADO")) {
            expireIn(order, "-1 second");
        }
        settlement.settleDue();
        if (status.equals("ENVIADO") || status.equals("ENTREGUE")) {
            admin(order, "ship", 200);
        }
        if (status.equals("ENTREGUE")) {
            admin(order, "deliver", 200);
        }
        if (status.equals("REEMBOLSADO")) {
            admin(order, "refund", 200);
        }
        String before = snapshot();
        UUID duplicate = UUID.randomUUID();
        db.sql("""
                INSERT INTO payment_attempt (id, order_id, method, scenario, status, process_after)
                VALUES (:id, :order, 'PIX_SIMULADO', 'APROVAR', 'PENDENTE', now())
                """).param("id", duplicate).param("order", order).update();

        assertTrue(settlement.settle(duplicate, order));

        assertEquals(before, snapshot());
    }

    @Test
    void adminTransitionsFollowTheStateMachine() {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 1);
        for (String action : List.of("ship", "deliver", "refund")) {
            assertEquals("INVALID_ORDER_STATE", admin(order, action, 409).code());
        }
        makeDue(attempt(user, order, "APROVAR"));
        settlement.settleDue();
        admin(order, "deliver", 409);
        admin(order, "refund", 409);
        assertEquals("ENVIADO", admin(order, "ship", 200).json().get("status").asString());
        admin(order, "ship", 409);
        assertEquals("ENTREGUE", admin(order, "deliver", 200).json().get("status").asString());
        admin(order, "refund", 409);
        assertEquals("ORDER_NOT_FOUND", admin(UUID.randomUUID(), "ship", 404).code());
        assertStock(product, 4, 0);
    }

    @Test
    void refundOnlySettlesAReconciliation() {
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 1);
        UUID attempt = attempt(user, order, "APROVAR");
        expireIn(order, "-1 second");
        makeDue(attempt);
        settlement.settleDue();

        var body = admin(order, "refund", 200).json();

        assertEquals("REEMBOLSADO", body.get("status").asString());
        assertEquals("REEMBOLSADO", body.get("payment").get("status").asString());
        assertOrder(order, "REEMBOLSADO", "REEMBOLSADO", "EXPIRADA");
        admin(order, "refund", 409);
        assertStock(product, 5, 0);
    }

    @Test
    void invalidPaymentRequestsAreRejected() {
        UUID order = place(user, product("10.00", 5), 1);
        for (String body : List.of("{}", "{\"method\":\"CARTAO\",\"scenario\":\"APROVAR\"}",
                "{\"method\":\"PIX_SIMULADO\",\"scenario\":\"0\"}")) {
            assertEquals(422, send(as(post("/api/v1/orders/" + order + "/payments"), user)
                    .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .status(), body);
        }
        assertEquals("IDEMPOTENCY_KEY_REQUIRED", pay(user, order, "x", "APROVAR").code());
        assertEquals(0, count("payment_attempt"));
    }

    private Result admin(UUID order, String action, int expected) {
        Result result = send(asAdmin(post("/api/v1/admin/orders/" + order + "/" + action)));
        assertEquals(expected, result.status(), result.body());
        return result;
    }

    private String snapshot() {
        return db.sql("""
                SELECT o.status || o.version || p.status || s.total_quantity || '/' || s.reserved_quantity || r.status
                FROM orders o JOIN payment p ON p.order_id = o.id
                JOIN stock_reservation r ON r.order_id = o.id JOIN stock s ON s.product_id = r.product_id
                """).query(String.class).single();
    }
}

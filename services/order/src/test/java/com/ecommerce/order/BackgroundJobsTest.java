package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class BackgroundJobsTest extends IntegrationTest {

    @Autowired
    IdempotencyStore idempotency;

    @Test
    void purgeDeletesEveryKeyOlderThanADayAcrossBatches() {
        keys("old", 2 * IdempotencyStore.PURGE_BATCH + 5, "25 hours");
        keys("recent", 3, "23 hours");

        assertEquals(2 * IdempotencyStore.PURGE_BATCH + 5, idempotency.purgeExpired());

        assertEquals(3, count("idempotency_key WHERE key LIKE 'recent-%'"));
        assertEquals(3, count("idempotency_key"));
    }

    @Test
    void settlementContinuesWhileTheBatchComesFull() {
        dueAttempts(205);

        assertEquals(205, settlement.settleDue());

        assertEquals(0, count("payment_attempt WHERE status = 'PENDENTE'"));
    }

    @Test
    void settlementStopsWhenAFullBatchDoesNotAdvance() {
        dueAttempts(100);
        db.sql("ALTER TABLE payment_attempt ADD CONSTRAINT chk_test_reject CHECK (status = 'PENDENTE') NOT VALID")
                .update();
        try {
            assertEquals(0, settlement.settleDue());
        } finally {
            db.sql("ALTER TABLE payment_attempt DROP CONSTRAINT chk_test_reject").update();
        }
        assertEquals(100, count("payment_attempt WHERE status = 'PENDENTE'"));
    }

    private void keys(String prefix, int quantity, String age) {
        db.sql("""
                INSERT INTO idempotency_key (user_id, operation, key, request_hash, created_at)
                SELECT gen_random_uuid(), 'CHECKOUT', :prefix || '-' || n, repeat('0', 64),
                       now() - CAST(:age AS interval)
                FROM generate_series(1, :quantity) n
                """).param("prefix", prefix).param("age", age).param("quantity", quantity).update();
    }

    /** Tentativas recusadas vencidas: a liquidação delas não depende de estoque. */
    private void dueAttempts(int quantity) {
        db.sql("""
                WITH o AS (
                    INSERT INTO orders (id, user_id, customer_name, status, total, expires_at)
                    SELECT gen_random_uuid(), gen_random_uuid(), '', 'AGUARDANDO_PAGAMENTO', 1,
                           now() + interval '1 hour'
                    FROM generate_series(1, :quantity) RETURNING id)
                INSERT INTO payment_attempt (id, order_id, method, scenario, status, process_after)
                SELECT gen_random_uuid(), id, 'PIX_SIMULADO', 'RECUSAR', 'PENDENTE', now() - interval '1 second' FROM o
                """).param("quantity", quantity).update();
    }
}

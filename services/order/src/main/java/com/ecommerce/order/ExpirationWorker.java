package com.ecommerce.order;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class ExpirationWorker {

    private static final Logger log = LoggerFactory.getLogger(ExpirationWorker.class);
    private static final int BATCH = 100;

    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final OrderLocks locks;
    private final OrderEvents events;

    public ExpirationWorker(JdbcClient db, TransactionTemplate transaction, OrderLocks locks, OrderEvents events) {
        this.db = db;
        this.transaction = transaction;
        this.locks = locks;
        this.events = events;
    }

    /** Continua enquanto os lotes vierem cheios, para o estoque de um pico não esperar várias rodadas. */
    public int expireDue() {
        int total = 0;
        while (true) {
            int expired = expireBatch();
            total += expired;
            if (expired < BATCH) {
                return total;
            }
        }
    }

    private int expireBatch() {
        List<UUID> due = db.sql("""
                        SELECT id FROM orders WHERE status = 'AGUARDANDO_PAGAMENTO' AND expires_at <= now()
                        ORDER BY expires_at, id LIMIT :batch
                        """)
                .param("batch", BATCH).query(UUID.class).list();
        int expired = 0;
        for (UUID orderId : due) {
            try {
                if (expire(orderId)) {
                    expired++;
                }
            } catch (RuntimeException exception) {
                log.error("order_expiration_failed orderId={}", orderId, exception);
            }
        }
        return expired;
    }

    public boolean expire(UUID orderId) {
        return transaction.execute(tx -> {
            if (!locks.tryClaim(orderId)) {
                return false;
            }
            OrderLocks.Locked order = locks.lock(orderId);
            if (order.status() != OrderStatus.AGUARDANDO_PAGAMENTO || !order.expired()) {
                return false;
            }
            locks.releaseReservations(orderId);
            locks.setStatus(orderId, OrderStatus.CANCELADO, "CANCELADO");
            events.publish("order.cancelled", orderId);
            return true;
        });
    }
}

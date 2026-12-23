package com.ecommerce.order;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class PaymentSettlementWorker {

    private static final Logger log = LoggerFactory.getLogger(PaymentSettlementWorker.class);
    private static final int BATCH = 100;

    private record Due(UUID attemptId, UUID orderId) {
    }

    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final OrderLocks locks;
    private final OrderEvents events;

    public PaymentSettlementWorker(JdbcClient db, TransactionTemplate transaction, OrderLocks locks,
            OrderEvents events) {
        this.db = db;
        this.transaction = transaction;
        this.locks = locks;
        this.events = events;
    }

    /**
     * Continua só enquanto o lote inteiro for liquidado: item que falha ou está com outra instância segue
     * pendente e voltaria no lote seguinte, num laço sem fim.
     */
    public int settleDue() {
        int total = 0;
        while (true) {
            int settled = settleBatch();
            total += settled;
            if (settled < BATCH) {
                return total;
            }
        }
    }

    private int settleBatch() {
        List<Due> due = db.sql("""
                        SELECT id, order_id FROM payment_attempt
                        WHERE status = 'PENDENTE' AND process_after <= now()
                        ORDER BY process_after, id LIMIT :batch
                        """)
                .param("batch", BATCH)
                .query((rs, n) -> new Due(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class)))
                .list();
        int settled = 0;
        for (Due attempt : due) {
            try {
                if (settle(attempt.attemptId(), attempt.orderId())) {
                    settled++;
                }
            } catch (RuntimeException exception) {
                log.error("payment_settlement_failed orderId={}", attempt.orderId(), exception);
            }
        }
        return settled;
    }

    /** False quando outra instância está com o pedido ou a tentativa já foi processada. */
    public boolean settle(UUID attemptId, UUID orderId) {
        return transaction.execute(tx -> {
            if (!locks.tryClaim(orderId)) {
                return false;
            }
            var scenario = db.sql("""
                            UPDATE payment_attempt
                            SET status = CASE scenario WHEN 'RECUSAR' THEN 'RECUSADA' ELSE 'APROVADA' END,
                                processed_at = now()
                            WHERE id = :id AND order_id = :order AND status = 'PENDENTE'
                            RETURNING scenario
                            """)
                    .param("id", attemptId).param("order", orderId).query(String.class).optional();
            if (scenario.isEmpty()) {
                return false;
            }
            if (!"RECUSAR".equals(scenario.get())) {
                approve(orderId);
            }
            return true;
        });
    }

    private void approve(UUID orderId) {
        OrderLocks.Locked order = locks.lock(orderId);
        if (order.status() == OrderStatus.AGUARDANDO_PAGAMENTO && !order.expired() && order.allReservationsActive()) {
            locks.consumeReservations(orderId);
            locks.setStatus(orderId, OrderStatus.PAGO, "CONFIRMADO");
            events.publish("order.paid", orderId);
        } else if (order.status() == OrderStatus.AGUARDANDO_PAGAMENTO || order.status() == OrderStatus.CANCELADO) {
            locks.releaseReservations(orderId);
            locks.setStatus(orderId, OrderStatus.RECONCILIACAO_PENDENTE, "RECONCILIACAO_PENDENTE");
            events.publish("order.payment_late", orderId);
            log.warn("payment_reconciliation_required orderId={}", orderId);
        }
    }
}

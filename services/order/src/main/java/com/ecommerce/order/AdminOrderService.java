package com.ecommerce.order;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AdminOrderService {

    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final OrderQueries orders;

    private final OrderEvents events;

    public AdminOrderService(JdbcClient db, TransactionTemplate transaction, OrderQueries orders,
            OrderEvents events) {
        this.db = db;
        this.transaction = transaction;
        this.orders = orders;
        this.events = events;
    }

    public AdminOrderResponse ship(UUID id) {
        return move(id, OrderStatus.PAGO, OrderStatus.ENVIADO);
    }

    public AdminOrderResponse deliver(UUID id) {
        return move(id, OrderStatus.ENVIADO, OrderStatus.ENTREGUE);
    }

    public AdminOrderResponse refund(UUID id) {
        return move(id, OrderStatus.RECONCILIACAO_PENDENTE, OrderStatus.REEMBOLSADO);
    }

    private AdminOrderResponse move(UUID id, OrderStatus from, OrderStatus to) {
        return transaction.execute(tx -> {
            int updated = db.sql("""
                            UPDATE orders SET status = :to, updated_at = now(), version = version + 1
                            WHERE id = :id AND status = :from
                            """)
                    .param("to", to.name()).param("id", id).param("from", from.name()).update();
            if (updated == 0) {
                orders.getForAdmin(id);
                throw Problems.invalidOrderState();
            }
            if (to == OrderStatus.REEMBOLSADO) {
                db.sql("UPDATE payment SET status = 'REEMBOLSADO', updated_at = now() WHERE order_id = :id")
                        .param("id", id).update();
                events.publish("order.refunded", id);
            }
            return orders.getForAdmin(id);
        });
    }
}

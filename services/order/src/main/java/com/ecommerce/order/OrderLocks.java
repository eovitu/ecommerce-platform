package com.ecommerce.order;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Locks dos processos em segundo plano. Devem ser chamados dentro de uma transação. */
@Component
public class OrderLocks {

    public record Locked(OrderStatus status, boolean expired, boolean allReservationsActive) {
    }

    private final JdbcClient db;
    private final StockEvents stockEvents;

    public OrderLocks(JdbcClient db, StockEvents stockEvents) {
        this.db = db;
        this.stockEvents = stockEvents;
    }

    public boolean tryClaim(UUID orderId) {
        return db.sql("SELECT pg_try_advisory_xact_lock(hashtextextended(:id, 0))")
                .param("id", orderId.toString()).query(Boolean.class).single();
    }

    /** Ordem: estoques por id, reservas, pedido, pagamento. */
    public Locked lock(UUID orderId) {
        db.sql("""
                        SELECT product_id FROM stock
                        WHERE product_id IN (SELECT product_id FROM order_item WHERE order_id = :id)
                        ORDER BY product_id FOR NO KEY UPDATE
                        """)
                .param("id", orderId).query(UUID.class).list();
        List<String> reservations = db.sql("""
                        SELECT status FROM stock_reservation WHERE order_id = :id
                        ORDER BY product_id FOR NO KEY UPDATE
                        """)
                .param("id", orderId).query(String.class).list();
        boolean allActive = !reservations.isEmpty() && reservations.stream().allMatch("ATIVA"::equals);
        Locked order = db.sql("""
                        SELECT status, expires_at <= now() AS expired FROM orders WHERE id = :id FOR NO KEY UPDATE
                        """)
                .param("id", orderId)
                .query((rs, n) -> new Locked(OrderStatus.valueOf(rs.getString("status")), rs.getBoolean("expired"),
                        allActive))
                .single();
        db.sql("SELECT order_id FROM payment WHERE order_id = :id FOR NO KEY UPDATE")
                .param("id", orderId).query(UUID.class).single();
        return order;
    }

    /** Devolve ao estoque só o que ainda está ATIVA, numa única instrução: nunca devolve duas vezes. */
    public void releaseReservations(UUID orderId) {
        db.sql("""
                        WITH released AS (
                            UPDATE stock_reservation SET status = 'EXPIRADA'
                            WHERE order_id = :id AND status = 'ATIVA' RETURNING product_id, quantity)
                        UPDATE stock s SET reserved_quantity = s.reserved_quantity - r.quantity, version = s.version + 1
                        FROM released r WHERE s.product_id = r.product_id
                        RETURNING s.product_id, new.version,
                                  old.total_quantity > old.reserved_quantity AS was_available,
                                  new.total_quantity > new.reserved_quantity AS available
                        """)
                .param("id", orderId).query(StockChange::from).list().stream()
                .filter(StockChange::crossedZero)
                .forEach(change -> stockEvents.availabilityChanged(
                        change.productId(), change.version(), change.available()));
    }

    public void consumeReservations(UUID orderId) {
        db.sql("""
                        WITH consumed AS (
                            UPDATE stock_reservation SET status = 'CONSUMIDA'
                            WHERE order_id = :id AND status = 'ATIVA' RETURNING product_id, quantity)
                        UPDATE stock s SET reserved_quantity = s.reserved_quantity - c.quantity,
                                           total_quantity = s.total_quantity - c.quantity, version = s.version + 1
                        FROM consumed c WHERE s.product_id = c.product_id
                        """)
                .param("id", orderId).update();
    }

    public void setStatus(UUID orderId, OrderStatus order, String payment) {
        db.sql("UPDATE orders SET status = :status, updated_at = now(), version = version + 1 WHERE id = :id")
                .param("status", order.name()).param("id", orderId).update();
        db.sql("UPDATE payment SET status = :status, updated_at = now() WHERE order_id = :id")
                .param("status", payment).param("id", orderId).update();
    }
}

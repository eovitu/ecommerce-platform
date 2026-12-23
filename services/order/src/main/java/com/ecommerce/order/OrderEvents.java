package com.ecommerce.order;

import com.ecommerce.platform.events.Outbox;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class OrderEvents {

    record Item(UUID productId, String name, int quantity, String unitPrice) {
    }

    record Data(UUID userId, String status, String total, List<Item> items) {
    }

    private record Order(UUID userId, String status, BigDecimal total, long version) {
    }

    private final JdbcClient db;
    private final Outbox outbox;

    public OrderEvents(JdbcClient db, Outbox outbox) {
        this.db = db;
        this.outbox = outbox;
    }

    /** Chamar na transação que mudou o pedido, depois da mudança: o evento leva o estado já gravado. */
    public void publish(String type, UUID orderId) {
        Order order = db.sql("SELECT user_id, status, total, version FROM orders WHERE id = :id")
                .param("id", orderId)
                .query((rs, n) -> new Order(rs.getObject("user_id", UUID.class), rs.getString("status"),
                        rs.getBigDecimal("total"), rs.getLong("version")))
                .single();
        List<Item> items = db.sql("SELECT * FROM order_item WHERE order_id = :id ORDER BY product_id")
                .param("id", orderId)
                .query((rs, n) -> new Item(rs.getObject("product_id", UUID.class), rs.getString("product_name"),
                        rs.getInt("quantity"), rs.getBigDecimal("unit_price").toPlainString()))
                .list();
        outbox.append("order.order", orderId.toString(), type, order.version(),
                new Data(order.userId(), order.status(), order.total().toPlainString(), items));
    }
}

package com.ecommerce.order;

import com.ecommerce.platform.web.Cursor;
import com.ecommerce.platform.web.CursorPage;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class OrderQueries {

    private static final Pattern ORDER_ID =
            Pattern.compile("\\p{XDigit}{8}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{12}");

    private record Row(OrderResponse order, OrderCustomer customer) {

        AdminOrderResponse admin() {
            return AdminOrderResponse.of(order, customer);
        }
    }

    // Uma só consulta para pedido, pagamento e última tentativa: os três saem do mesmo instante do banco.
    private static final String SELECT = """
            SELECT o.id, o.user_id, o.customer_name, o.status, o.total, o.expires_at, o.created_at,
                   now() AS server_time,
                   p.status AS payment_status, a.id AS attempt_id, a.method, a.scenario, a.status AS attempt_status,
                   a.created_at AS attempt_created_at, a.processed_at
            FROM orders o
            JOIN payment p ON p.order_id = o.id
            LEFT JOIN LATERAL (SELECT * FROM payment_attempt WHERE order_id = o.id
                               ORDER BY created_at DESC, id DESC LIMIT 1) a ON true
            """;

    private final JdbcClient db;

    public OrderQueries(JdbcClient db) {
        this.db = db;
    }

    /** Com owner nulo não filtra o dono (uso administrativo). */
    public OrderResponse get(UUID id, UUID owner) {
        return find(id, owner).order();
    }

    public AdminOrderResponse getForAdmin(UUID id) {
        return find(id, null).admin();
    }

    private Row find(UUID id, UUID owner) {
        StringBuilder sql = new StringBuilder(SELECT).append(" WHERE o.id = :id");
        Map<String, Object> params = new HashMap<>(Map.of("id", id));
        if (owner != null) {
            sql.append(" AND o.user_id = :owner");
            params.put("owner", owner);
        }
        List<Row> found = withItems(db.sql(sql.toString()).params(params).query(this::row).list());
        if (found.isEmpty()) {
            throw Problems.orderNotFound();
        }
        return found.getFirst();
    }

    public CursorPage<OrderResponse> list(UUID owner, String cursor, int limit) {
        return CursorPage.of(rows(owner, null, null, null, null, cursor, limit), limit, OrderQueries::cursor,
                Row::order);
    }

    /** q é o id exato do pedido ou um trecho do nome do cliente. */
    public CursorPage<AdminOrderResponse> listForAdmin(OrderStatus status, Instant from, Instant to, String q,
            String cursor, int limit) {
        return CursorPage.of(rows(null, status, from, to, q, cursor, limit), limit, OrderQueries::cursor,
                Row::admin);
    }

    private static Cursor cursor(Row row) {
        return new Cursor(row.order().createdAt(), row.order().id());
    }

    private List<Row> rows(UUID owner, OrderStatus status, Instant from, Instant to, String q, String cursor,
            int limit) {
        StringBuilder sql = new StringBuilder(SELECT).append(" WHERE true");
        Map<String, Object> params = new HashMap<>();
        if (owner != null) {
            sql.append(" AND o.user_id = :owner");
            params.put("owner", owner);
        }
        if (status != null) {
            sql.append(" AND o.status = :status");
            params.put("status", status.name());
        }
        if (from != null) {
            sql.append(" AND o.created_at >= :from");
            params.put("from", utc(from));
        }
        if (to != null) {
            sql.append(" AND o.created_at < :to");
            params.put("to", utc(to));
        }
        if (q != null) {
            if (ORDER_ID.matcher(q).matches()) {
                sql.append(" AND o.id = :id");
                params.put("id", UUID.fromString(q));
            } else {
                // position em vez de LIKE: % e _ são texto.
                sql.append(" AND position(lower(:q) IN lower(o.customer_name)) > 0");
                params.put("q", q);
            }
        }
        Cursor after = Cursor.decode(cursor);
        if (after != null) {
            sql.append(" AND (o.created_at, o.id) < (:at, :after)");
            params.put("at", utc(after.at()));
            params.put("after", after.id());
        }
        sql.append(" ORDER BY o.created_at DESC, o.id DESC LIMIT :limit");
        params.put("limit", limit + 1);
        return withItems(db.sql(sql.toString()).params(params).query(this::row).list());
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private Row row(ResultSet rs, int number) throws SQLException {
        String name = rs.getString("customer_name");
        return new Row(order(rs), new OrderCustomer(rs.getObject("user_id", UUID.class),
                name.isBlank() ? null : name));
    }

    private OrderResponse order(ResultSet rs) throws SQLException {
        UUID attemptId = rs.getObject("attempt_id", UUID.class);
        AttemptView attempt = attemptId == null ? null : new AttemptView(attemptId, rs.getString("method"),
                rs.getString("scenario"), rs.getString("attempt_status"), instant(rs, "attempt_created_at"),
                instant(rs, "processed_at"));
        return new OrderResponse(rs.getObject("id", UUID.class), OrderStatus.valueOf(rs.getString("status")),
                rs.getObject("total", BigDecimal.class), instant(rs, "expires_at"), instant(rs, "server_time"),
                instant(rs, "created_at"), new ArrayList<>(),
                new PaymentView(rs.getString("payment_status"), attempt));
    }

    private List<Row> withItems(List<Row> orders) {
        if (orders.isEmpty()) {
            return orders;
        }
        Map<UUID, List<OrderItemResponse>> items = new HashMap<>();
        orders.forEach(row -> items.put(row.order().id(), row.order().items()));
        db.sql("SELECT * FROM order_item WHERE order_id IN (:ids) ORDER BY order_id, product_id")
                .param("ids", items.keySet())
                .query(rs -> {
                    items.get(rs.getObject("order_id", UUID.class)).add(new OrderItemResponse(
                            rs.getObject("product_id", UUID.class), rs.getString("product_name"),
                            rs.getString("image_url"), rs.getBigDecimal("unit_price"), rs.getInt("quantity")));
                });
        return orders;
    }
}

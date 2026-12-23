package com.ecommerce.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Uma venda conta no dia, em São Paulo, em que o pagamento foi aprovado. */
@Component
public class SalesQueries {

    static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final int MAX_DAYS = 366;
    private static final int DEFAULT_DAYS = 30;
    private static final LocalDate MIN = LocalDate.of(1970, 1, 1);
    private static final LocalDate MAX = LocalDate.of(9999, 1, 1);

    // updated_at do pagamento confirmado é o momento da aprovação: nada mais altera essa linha.
    private static final String SOLD = """
            FROM payment p JOIN orders o ON o.id = p.order_id
            """;
    private static final String SOLD_WHERE = """
             WHERE p.status = 'CONFIRMADO' AND p.updated_at >= :from AND p.updated_at < :to
              AND o.status IN ('PAGO', 'ENVIADO', 'ENTREGUE')
            """;

    private final JdbcClient db;
    private final TransactionTemplate snapshot;

    public SalesQueries(JdbcClient db, TransactionTemplate transaction) {
        this.db = db;
        // Os blocos precisam contar a mesma história, mesmo com vendas acontecendo.
        this.snapshot = new TransactionTemplate(transaction.getTransactionManager());
        snapshot.setIsolationLevel(TransactionTemplate.ISOLATION_REPEATABLE_READ);
        snapshot.setReadOnly(true);
    }

    public SalesResponse report(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(ZONE);
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS - 1);
        if (start.isBefore(MIN) || end.isAfter(MAX) || end.isBefore(start)) {
            throw Problems.validation("Período inválido.");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days > MAX_DAYS) {
            throw Problems.validation("O período aceita até " + MAX_DAYS + " dias.");
        }
        return snapshot.execute(tx -> {
            Map<String, Object> period = period(start, end);
            Map<LocalDate, SalesResponse.SalesDay> sold = daily(period);
            List<SalesResponse.SalesDay> series = start.datesUntil(end.plusDays(1))
                    .map(day -> sold.getOrDefault(day, new SalesResponse.SalesDay(day, money(BigDecimal.ZERO), 0)))
                    .toList();
            BigDecimal revenue = money(series.stream().map(SalesResponse.SalesDay::revenue)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            long orders = series.stream().mapToLong(SalesResponse.SalesDay::orders).sum();
            return new SalesResponse(start, end, revenue, orders, ticket(revenue, orders),
                    totals(period(start.minusDays(days), start.minusDays(1))), series, topProducts(period),
                    byStatus(period));
        });
    }

    private static Map<String, Object> period(LocalDate from, LocalDate to) {
        return Map.of("from", startOf(from), "to", startOf(to.plusDays(1)));
    }

    private static OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay(ZONE).toOffsetDateTime();
    }

    private Map<LocalDate, SalesResponse.SalesDay> daily(Map<String, Object> period) {
        return db.sql("SELECT CAST(p.updated_at AT TIME ZONE 'America/Sao_Paulo' AS date) AS day, "
                        + "sum(o.total) AS revenue, count(*) AS orders " + SOLD + SOLD_WHERE + " GROUP BY 1")
                .params(period)
                .query((rs, n) -> new SalesResponse.SalesDay(rs.getObject("day", LocalDate.class),
                        money(rs.getBigDecimal("revenue")), rs.getLong("orders")))
                .list().stream().collect(Collectors.toMap(SalesResponse.SalesDay::date, Function.identity()));
    }

    private SalesResponse.SalesTotals totals(Map<String, Object> period) {
        return db.sql("SELECT coalesce(sum(o.total), 0) AS revenue, count(*) AS orders " + SOLD + SOLD_WHERE)
                .params(period)
                .query((rs, n) -> {
                    BigDecimal revenue = money(rs.getBigDecimal("revenue"));
                    long orders = rs.getLong("orders");
                    return new SalesResponse.SalesTotals(revenue, orders, ticket(revenue, orders));
                })
                .single();
    }

    private List<SalesResponse.SalesProduct> topProducts(Map<String, Object> period) {
        return db.sql("""
                        SELECT t.product_id, coalesce(r.name, t.name) AS name,
                               coalesce(r.image_url, t.image_url) AS image_url, t.quantity, t.revenue
                        FROM (SELECT i.product_id, max(i.product_name) AS name, max(i.image_url) AS image_url,
                                     sum(i.quantity) AS quantity, sum(i.unit_price * i.quantity) AS revenue
                        """ + SOLD + " JOIN order_item i ON i.order_id = o.id " + SOLD_WHERE + """
                              GROUP BY i.product_id
                              ORDER BY revenue DESC, quantity DESC, i.product_id LIMIT 10) t
                        LEFT JOIN product_replica r ON r.product_id = t.product_id
                        ORDER BY t.revenue DESC, t.quantity DESC, t.product_id
                        """)
                .params(period)
                .query((rs, n) -> new SalesResponse.SalesProduct(rs.getObject("product_id", UUID.class),
                        rs.getString("name"), rs.getString("image_url"), rs.getLong("quantity"),
                        money(rs.getBigDecimal("revenue"))))
                .list();
    }

    private List<SalesResponse.SalesStatus> byStatus(Map<String, Object> period) {
        return db.sql("""
                        SELECT status, count(*) AS total FROM orders
                        WHERE created_at >= :from AND created_at < :to GROUP BY status
                        """)
                .params(period)
                .query((rs, n) -> new SalesResponse.SalesStatus(OrderStatus.valueOf(rs.getString("status")),
                        rs.getLong("total")))
                .list().stream().sorted(Comparator.comparing(SalesResponse.SalesStatus::status)).toList();
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2);
    }

    private static BigDecimal ticket(BigDecimal revenue, long orders) {
        return orders == 0 ? money(BigDecimal.ZERO)
                : revenue.divide(BigDecimal.valueOf(orders), 2, RoundingMode.HALF_UP);
    }
}

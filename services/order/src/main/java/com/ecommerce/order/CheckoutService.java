package com.ecommerce.order;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.CurrentUser;
import com.ecommerce.platform.web.FieldProblem;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CheckoutService {

    private static final String OPERATION = "CHECKOUT";
    private static final int MAX_PRODUCTS = 20;
    private static final int MAX_NAME = 255;

    private static final class Line {
        private int quantity;
        private final int firstIndex;
        private final TreeSet<BigDecimal> expectedPrices = new TreeSet<>();

        private Line(int firstIndex) {
            this.firstIndex = firstIndex;
        }
    }

    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final IdempotencyStore idempotency;
    private final ProductReplica replica;
    private final OrderQueries orders;
    private final OrderEvents orderEvents;
    private final StockEvents stockEvents;
    private final OrderProperties properties;
    private final StockLock stockLock;

    public CheckoutService(JdbcClient db, TransactionTemplate transaction, IdempotencyStore idempotency,
            ProductReplica replica, OrderQueries orders, OrderEvents orderEvents, StockEvents stockEvents,
            OrderProperties properties, StockLock stockLock) {
        this.db = db;
        this.transaction = transaction;
        this.idempotency = idempotency;
        this.replica = replica;
        this.orders = orders;
        this.orderEvents = orderEvents;
        this.stockEvents = stockEvents;
        this.properties = properties;
        this.stockLock = stockLock;
    }

    public IdempotencyStore.Stored<OrderResponse> checkout(CurrentUser user, String key, CheckoutRequest request) {
        IdempotencyStore.requireKey(key);
        Map<UUID, Line> lines = merge(request.items());
        String hash = IdempotencyStore.hash(canonical(lines));
        var stored = idempotency.find(user.id(), OPERATION, key, hash, OrderResponse.class);
        if (stored.isPresent()) {
            return atCurrentTime(stored.get());
        }

        // O preço é conferido já com a chave reservada: a repetição de um pedido em andamento espera por ele.
        try (var held = stockLock.acquire(lines.keySet())) {
            var result = transaction.execute(status -> idempotency
                    .claim(user.id(), OPERATION, key, hash, OrderResponse.class)
                    .orElseGet(() -> {
                        Map<UUID, ProductReplica.Product> products = replica.products(lines.keySet());
                        check(lines, products);
                        return idempotency.save(user.id(), OPERATION, key, HttpStatus.CREATED.value(),
                                place(user, lines, products));
                    }));
            return result.replayed() ? atCurrentTime(result) : result;
        }
    }

    /** O cliente conta o prazo da reserva a partir de serverTime; o gravado já está velho na repetição. */
    private IdempotencyStore.Stored<OrderResponse> atCurrentTime(IdempotencyStore.Stored<OrderResponse> stored) {
        Instant now = db.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
        return new IdempotencyStore.Stored<>(stored.status(), stored.body().withServerTime(now), true);
    }

    private Map<UUID, Line> merge(List<CheckoutItem> items) {
        // UUID.compareTo compara com sinal e difere da ordem do PostgreSQL; o texto segue a mesma ordem do banco.
        Map<UUID, Line> lines = new TreeMap<>((a, b) -> a.toString().compareTo(b.toString()));
        for (int index = 0; index < items.size(); index++) {
            CheckoutItem item = items.get(index);
            int position = index;
            Line line = lines.computeIfAbsent(item.productId(), id -> new Line(position));
            try {
                line.quantity = Math.addExact(line.quantity, item.quantity());
            } catch (ArithmeticException exception) {
                throw tooManyUnits();
            }
            line.expectedPrices.add(new BigDecimal(item.expectedUnitPrice()).setScale(2));
        }
        if (lines.size() > MAX_PRODUCTS) {
            throw Problems.validation("O pedido aceita até " + MAX_PRODUCTS + " produtos diferentes.");
        }
        if (lines.values().stream().anyMatch(line -> line.quantity > properties.maxUnitsPerProduct())) {
            throw tooManyUnits();
        }
        return lines;
    }

    private ApiException tooManyUnits() {
        return Problems.validation(
                "Limite de " + properties.maxUnitsPerProduct() + " unidades por produto no pedido.");
    }

    private static String canonical(Map<UUID, Line> lines) {
        StringBuilder text = new StringBuilder();
        lines.forEach((id, line) -> text.append(id).append(':').append(line.quantity).append(':')
                .append(line.expectedPrices).append(';'));
        return text.toString();
    }

    private static void check(Map<UUID, Line> lines, Map<UUID, ProductReplica.Product> products) {
        List<FieldProblem> unavailable = new ArrayList<>();
        List<FieldProblem> changed = new ArrayList<>();
        lines.forEach((id, line) -> {
            ProductReplica.Product product = products.get(id);
            if (product == null || product.archived()) {
                unavailable.add(new FieldProblem("items[" + line.firstIndex + "].productId", "Produto indisponível.",
                        id, null));
            } else if (line.expectedPrices.stream().anyMatch(price -> price.compareTo(product.price()) != 0)) {
                String price = product.price().setScale(2).toPlainString();
                changed.add(new FieldProblem("items[" + line.firstIndex + "].expectedUnitPrice",
                        "Preço atual: " + price, id, price));
            }
        });
        if (!unavailable.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "PRODUCT_UNAVAILABLE", "Produto indisponível",
                    "Um ou mais produtos não estão à venda.").withErrors(unavailable);
        }
        if (!changed.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "PRICE_CHANGED", "Preço alterado",
                    "O preço de um ou mais produtos mudou.").withErrors(changed);
        }
    }

    /** Ordem dos locks: chave de idempotência, guarda do comprador, estoques em ordem crescente. */
    private OrderResponse place(CurrentUser user, Map<UUID, Line> lines, Map<UUID, ProductReplica.Product> products) {
        db.sql("""
                        INSERT INTO checkout_guard (user_id) VALUES (:user)
                        ON CONFLICT (user_id) DO UPDATE SET user_id = EXCLUDED.user_id
                        """)
                .param("user", user.id()).update();
        int active = db.sql("""
                        SELECT count(*) FROM orders
                        WHERE user_id = :user AND status = 'AGUARDANDO_PAGAMENTO' AND expires_at > now()
                        """)
                .param("user", user.id()).query(Integer.class).single();
        if (active >= properties.maxActivePerUser()) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_LIMIT_EXCEEDED", "Limite de pedidos atingido",
                    "Pague um dos pedidos em aberto ou aguarde a reserva expirar.");
        }

        UUID orderId = UUID.randomUUID();
        BigDecimal total = BigDecimal.ZERO;
        for (var entry : lines.entrySet()) {
            total = total.add(products.get(entry.getKey()).price()
                    .multiply(BigDecimal.valueOf(entry.getValue().quantity)));
        }
        db.sql("""
                        INSERT INTO orders (id, user_id, customer_name, status, total, expires_at)
                        VALUES (:id, :user, :name, 'AGUARDANDO_PAGAMENTO', :total,
                                now() + make_interval(secs => :seconds))
                        """)
                .param("id", orderId).param("user", user.id())
                .param("name", customerName(user.name())).param("total", total)
                .param("seconds", properties.reservationDuration().toMillis() / 1000.0).update();
        lines.forEach((id, line) -> {
            ProductReplica.Product product = products.get(id);
            db.sql("""
                            INSERT INTO order_item (order_id, product_id, product_name, image_url, unit_price, quantity)
                            VALUES (:order, :product, :name, :image, :price, :quantity)
                            """)
                    .param("order", orderId).param("product", id).param("name", product.name())
                    .param("image", product.imageUrl()).param("price", product.price())
                    .param("quantity", line.quantity).update();
        });
        db.sql("INSERT INTO payment (order_id, status) VALUES (:order, 'PENDENTE')").param("order", orderId).update();

        lines.forEach((id, line) -> {
            StockChange change = db.sql("""
                            UPDATE stock SET reserved_quantity = reserved_quantity + :quantity, version = version + 1
                            WHERE product_id = :product AND total_quantity - reserved_quantity >= :quantity
                            RETURNING product_id, new.version,
                                      old.total_quantity > old.reserved_quantity AS was_available,
                                      new.total_quantity > new.reserved_quantity AS available
                            """)
                    .param("quantity", line.quantity).param("product", id)
                    .query(StockChange::from).optional()
                    .orElseThrow(() -> outOfStock(id, line));
            if (change.crossedZero()) {
                stockEvents.availabilityChanged(id, change.version(), change.available());
            }
        });
        lines.forEach((id, line) -> db.sql("""
                        INSERT INTO stock_reservation (id, product_id, order_id, quantity, expires_at, status)
                        SELECT :id, :product, id, :quantity, expires_at, 'ATIVA' FROM orders WHERE id = :order
                        """)
                .param("id", UUID.randomUUID()).param("product", id).param("quantity", line.quantity)
                .param("order", orderId).update());
        orderEvents.publish("order.created", orderId);
        return orders.get(orderId, user.id());
    }

    /** Vem de um token assinado, mas é texto livre: o banco recusa o caractere nulo e a coluna tem 255. */
    private static String customerName(String name) {
        if (name == null) {
            return "";
        }
        String clean = name.replace("\u0000", "");
        return clean.codePointCount(0, clean.length()) <= MAX_NAME
                ? clean : clean.substring(0, clean.offsetByCodePoints(0, MAX_NAME));
    }

    private ApiException outOfStock(UUID productId, Line line) {
        int available = db.sql("SELECT total_quantity - reserved_quantity FROM stock WHERE product_id = :product")
                .param("product", productId).query(Integer.class).optional().orElse(0);
        return new ApiException(HttpStatus.CONFLICT, "OUT_OF_STOCK", "Estoque insuficiente",
                "Um ou mais produtos não têm a quantidade pedida.")
                .withErrors(List.of(new FieldProblem("items[" + line.firstIndex + "].quantity",
                        "Disponível: " + available, productId, null)));
    }
}

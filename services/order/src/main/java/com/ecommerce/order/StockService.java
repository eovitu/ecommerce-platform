package com.ecommerce.order;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.Cursor;
import com.ecommerce.platform.web.CursorPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StockService {

    private static final String OPERATION = "REPLENISHMENT";
    private static final int MAX_IDS = 50;
    private static final int LOW_STOCK_LIMIT = 5;

    private record Replenished(StockResponse stock, long version, boolean created, boolean wasAvailable) {
    }

    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final IdempotencyStore idempotency;
    private final ProductReplica replica;
    private final StockEvents events;

    public StockService(JdbcClient db, TransactionTemplate transaction, IdempotencyStore idempotency,
            ProductReplica replica, StockEvents events) {
        this.db = db;
        this.idempotency = idempotency;
        this.transaction = transaction;
        this.replica = replica;
        this.events = events;
    }

    public StockAvailabilityList availability(List<UUID> productIds) {
        // Uma vírgula sobrando na URL vira um item nulo.
        if (productIds.isEmpty() || productIds.size() > MAX_IDS || productIds.contains(null)) {
            throw Problems.validation("Informe de 1 a " + MAX_IDS + " produtos.");
        }
        Map<UUID, Integer> available = new HashMap<>();
        db.sql("SELECT * FROM stock WHERE product_id IN (:ids)").param("ids", productIds)
                .query(this::stock).list()
                .forEach(stock -> available.put(stock.productId(), stock.availableQuantity()));
        return new StockAvailabilityList(productIds.stream().distinct().map(id -> {
            int quantity = available.getOrDefault(id, 0);
            String status = quantity == 0 ? "OUT_OF_STOCK" : quantity <= LOW_STOCK_LIMIT ? "LOW_STOCK" : "IN_STOCK";
            return new StockAvailability(id, status);
        }).toList());
    }

    /** Junta réplica e estoque: um produto novo, sem reposição, aparece zerado para poder ser reposto. */
    public CursorPage<StockItem> list(String q, StockLevel level, boolean includeArchived, String cursor,
            int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT * FROM (
                    SELECT coalesce(r.product_id, s.product_id) AS product_id, r.name, r.image_url, r.price, r.status,
                           coalesce(r.name, '') AS sort_name,
                           coalesce(s.total_quantity, 0) AS total_quantity,
                           coalesce(s.reserved_quantity, 0) AS reserved_quantity
                    FROM product_replica r FULL JOIN stock s ON s.product_id = r.product_id) item
                WHERE true
                """);
        Map<String, Object> params = new HashMap<>();
        if (!includeArchived) {
            sql.append(" AND status = 'ACTIVE'");
        }
        if (q != null) {
            // position em vez de LIKE: % e _ são texto.
            sql.append(" AND position(lower(:q) IN lower(name)) > 0");
            params.put("q", q);
        }
        if (level == StockLevel.OUT_OF_STOCK) {
            sql.append(" AND total_quantity = reserved_quantity");
        } else if (level == StockLevel.LOW_STOCK) {
            sql.append(" AND total_quantity - reserved_quantity BETWEEN 1 AND ").append(LOW_STOCK_LIMIT);
        }
        NameCursor after = NameCursor.decode(cursor);
        if (after != null) {
            sql.append(" AND (sort_name, product_id) > (:name, :after)");
            params.put("name", after.name());
            params.put("after", after.id());
        }
        sql.append(" ORDER BY sort_name, product_id LIMIT :limit");
        params.put("limit", limit + 1);
        List<StockItem> rows = db.sql(sql.toString()).params(params).query((rs, n) -> {
            int total = rs.getInt("total_quantity");
            int reserved = rs.getInt("reserved_quantity");
            return new StockItem(rs.getObject("product_id", UUID.class), rs.getString("name"),
                    rs.getString("image_url"), rs.getBigDecimal("price"), total, reserved, total - reserved);
        }).list();
        boolean more = rows.size() > limit;
        List<StockItem> page = more ? rows.subList(0, limit) : rows;
        String next = more ? new NameCursor(page.getLast().name() == null ? "" : page.getLast().name(),
                page.getLast().productId()).encode() : null;
        return new CursorPage<>(List.copyOf(page), next);
    }

    public CursorPage<ReplenishmentView> replenishments(UUID productId, String cursor, int limit) {
        Cursor after = Cursor.decode(cursor);
        StringBuilder sql = new StringBuilder("SELECT * FROM stock_replenishment WHERE product_id = :product");
        Map<String, Object> params = new HashMap<>(Map.of("product", productId, "limit", limit + 1));
        if (after != null) {
            sql.append(" AND (created_at, id) < (:at, :after)");
            params.put("at", after.at().atOffset(ZoneOffset.UTC));
            params.put("after", after.id());
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT :limit");
        List<ReplenishmentView> rows = db.sql(sql.toString()).params(params)
                .query((rs, n) -> new ReplenishmentView(rs.getObject("id", UUID.class), rs.getInt("quantity"),
                        rs.getString("reason"), rs.getObject("actor_id", UUID.class),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
        if (rows.isEmpty() && !exists(productId)) {
            throw productNotFound();
        }
        return CursorPage.of(rows, limit, row -> new Cursor(row.createdAt(), row.id()), row -> row);
    }

    private boolean exists(UUID productId) {
        return db.sql("SELECT count(*) FROM stock WHERE product_id = :id").param("id", productId)
                .query(Integer.class).single() > 0 || replica.products(List.of(productId)).containsKey(productId);
    }

    private static ApiException productNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Produto não encontrado",
                "O produto informado não existe.");
    }

    public IdempotencyStore.Stored<StockResponse> replenish(UUID productId, String key,
            ReplenishmentRequest request, UUID actorId) {
        IdempotencyStore.requireKey(key);
        String hash = IdempotencyStore.hash(productId + ":" + request.quantity() + ":" + request.reason());
        var stored = idempotency.find(actorId, OPERATION, key, hash, StockResponse.class);
        if (stored.isPresent()) {
            return stored.get();
        }
        if (!exists(productId)) {
            throw productNotFound();
        }
        return transaction.execute(tx -> idempotency
                .claim(actorId, OPERATION, key, hash, StockResponse.class)
                .orElseGet(() -> idempotency.save(actorId, OPERATION, key, HttpStatus.OK.value(),
                        add(productId, request, actorId))));
    }

    private StockResponse add(UUID productId, ReplenishmentRequest request, UUID actorId) {
        Replenished replenished = db.sql("""
                        INSERT INTO stock (product_id, total_quantity) VALUES (:id, :quantity)
                        ON CONFLICT (product_id) DO UPDATE
                        SET total_quantity = stock.total_quantity + EXCLUDED.total_quantity,
                            version = stock.version + 1
                        WHERE stock.total_quantity <= 2147483647 - EXCLUDED.total_quantity
                        RETURNING new.*, old.product_id IS NULL AS created,
                                  COALESCE(old.total_quantity > old.reserved_quantity, false) AS was_available
                        """)
                .param("id", productId).param("quantity", request.quantity())
                .query((rs, n) -> new Replenished(stock(rs, n), rs.getLong("version"), rs.getBoolean("created"),
                        rs.getBoolean("was_available")))
                .optional()
                .orElseThrow(() -> Problems.validation("A quantidade excede o limite do estoque."));
        db.sql("""
                        INSERT INTO stock_replenishment (id, product_id, quantity, reason, actor_id)
                        VALUES (:id, :product, :quantity, :reason, :actor)
                        """)
                .param("id", UUID.randomUUID()).param("product", productId).param("quantity", request.quantity())
                .param("reason", request.reason()).param("actor", actorId).update();
        boolean available = replenished.stock().availableQuantity() > 0;
        if (replenished.created() || replenished.wasAvailable() != available) {
            events.availabilityChanged(productId, replenished.version(), available);
        }
        return replenished.stock();
    }

    private StockResponse stock(ResultSet rs, int row) throws SQLException {
        int total = rs.getInt("total_quantity");
        int reserved = rs.getInt("reserved_quantity");
        return new StockResponse(rs.getObject("product_id", UUID.class), total, reserved, total - reserved);
    }
}

package com.ecommerce.search;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cópia local dos produtos. Cada mudança ganha uma revisão, e o worker leva ao índice as que faltam. */
@Repository
class ProductStore {

    record Row(UUID id, JsonNode data, boolean available, long sold, long revision) {

        boolean active() {
            return "ACTIVE".equals(data.path("status").asString());
        }
    }

    record Totals(long expected, long pending, long rejected) {
    }

    private static final String COLUMNS = "SELECT id, data::text AS data, available, sold, revision FROM product ";

    private final JdbcClient db;
    private final JsonMapper json;

    ProductStore(JdbcClient db, JsonMapper json) {
        this.db = db;
        this.json = json;
    }

    void saveProduct(UUID id, long version, JsonNode data) {
        db.sql("""
                INSERT INTO product AS p (id, version, data, revision)
                VALUES (:id, :version, CAST(:data AS jsonb), next_revision(0))
                ON CONFLICT (id) DO UPDATE SET version = excluded.version, data = excluded.data,
                       revision = next_revision(p.revision), index_error = NULL
                WHERE p.version < excluded.version
                """).param("id", id).param("version", version).param("data", json.writeValueAsString(data)).update();
    }

    void saveAvailability(UUID id, long version, boolean available) {
        db.sql("""
                INSERT INTO product AS p (id, available, stock_version, revision)
                VALUES (:id, :available, :version, next_revision(0))
                ON CONFLICT (id) DO UPDATE SET available = excluded.available,
                       stock_version = excluded.stock_version, revision = next_revision(p.revision)
                WHERE p.stock_version < excluded.stock_version
                """).param("id", id).param("available", available).param("version", version).update();
    }

    void addSold(UUID id, long quantity) {
        db.sql("""
                INSERT INTO product AS p (id, sold, revision) VALUES (:id, :quantity, next_revision(0))
                ON CONFLICT (id) DO UPDATE SET sold = p.sold + excluded.sold, revision = next_revision(p.revision)
                """).param("id", id).param("quantity", quantity).update();
    }

    List<Row> pending(int limit) {
        return rows(db.sql(COLUMNS + "WHERE revision <> indexed_revision AND data IS NOT NULL ORDER BY revision LIMIT :n")
                .param("n", limit));
    }

    /** Os ativos em ordem de id, para a reindexação. */
    List<Row> after(UUID lastId, int limit) {
        return rows(db.sql(COLUMNS + """
                        WHERE data->>'status' = 'ACTIVE' AND (CAST(:last AS uuid) IS NULL OR id > :last)
                        ORDER BY id LIMIT :n""")
                .param("last", lastId, java.sql.Types.OTHER).param("n", limit));
    }

    /** Só a revisão que foi lida: se o produto mudou de novo enquanto isso, ele continua pendente. */
    void markIndexed(Collection<Row> rows, Map<UUID, String> rejected) {
        // Em ordem de id, como as vendas são gravadas, para os dois não se travarem.
        for (Row row : rows.stream().sorted(Comparator.comparing(Row::id)).toList()) {
            db.sql("UPDATE product SET indexed_revision = :revision, index_error = :error WHERE id = :id")
                    .param("revision", row.revision()).param("error", rejected.get(row.id())).param("id", row.id())
                    .update();
        }
    }

    /** O índice novo dá o veredito: ele pode aceitar o que o antigo recusava, e o contrário. */
    void markCopied(Collection<Row> rows, Map<UUID, String> rejected) {
        db.sql("UPDATE product SET index_error = NULL WHERE index_error IS NOT NULL AND id IN (:ids)")
                .param("ids", rows.stream().map(Row::id).toList()).update();
        rejected.forEach((id, error) -> db.sql("UPDATE product SET index_error = :error WHERE id = :id")
                .param("error", error).param("id", id).update());
    }

    Totals totals() {
        return db.sql("""
                SELECT count(*) FILTER (WHERE data->>'status' = 'ACTIVE' AND index_error IS NULL) AS expected,
                       count(*) FILTER (WHERE revision <> indexed_revision AND data IS NOT NULL) AS pending,
                       count(*) FILTER (WHERE index_error IS NOT NULL) AS rejected
                FROM product
                """).query((row, n) -> new Totals(row.getLong("expected"), row.getLong("pending"),
                row.getLong("rejected"))).single();
    }

    private List<Row> rows(JdbcClient.StatementSpec statement) {
        return statement.query((row, n) -> new Row(row.getObject("id", UUID.class),
                json.readTree(row.getString("data")), row.getBoolean("available"), row.getLong("sold"),
                row.getLong("revision"))).list();
    }
}

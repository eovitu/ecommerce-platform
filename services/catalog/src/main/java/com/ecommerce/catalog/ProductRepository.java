package com.ecommerce.catalog;

import com.ecommerce.platform.web.Cursor;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ProductRepository {

    private static final String SELECT =
            "SELECT p.id, p.name, p.description, p.price, p.status, p.version, p.created_at, p.updated_at, "
                    + "coalesce(a.available, false) AS available "
                    + "FROM product p LEFT JOIN product_availability a ON a.product_id = p.id WHERE true";

    record Row(UUID id, String name, String description, BigDecimal price, ProductStatus status, long version,
            Instant createdAt, Instant updatedAt, boolean available) {
    }

    private final JdbcClient jdbc;

    ProductRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Row> find(UUID id) {
        return jdbc.sql(SELECT + " AND p.id = :id").param("id", id).query(ProductRepository::row).optional();
    }

    List<Row> findAll(Collection<UUID> ids) {
        return jdbc.sql(SELECT + " AND p.id IN (:ids)").param("ids", ids).query(ProductRepository::row).list();
    }

    /** Devolve até limit + 1 linhas, das mais novas para as mais antigas. Filtros nulos são ignorados. */
    List<Row> page(ProductStatus status, UUID categoryId, String name, Cursor after, int limit) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();
        if (status != null) {
            sql.append(" AND p.status = :status");
            params.put("status", status.name());
        }
        if (categoryId != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM product_category pc "
                    + "WHERE pc.product_id = p.id AND pc.category_id = :category)");
            params.put("category", categoryId);
        }
        if (name != null && !name.isBlank()) {
            // strpos em vez de LIKE: % e _ são texto comum.
            sql.append(" AND strpos(lower(p.name), lower(:name)) > 0");
            params.put("name", name.strip());
        }
        if (after != null) {
            sql.append(" AND (p.created_at, p.id) < (:at, :id)");
            params.put("at", OffsetDateTime.ofInstant(after.at(), ZoneOffset.UTC));
            params.put("id", after.id());
        }
        sql.append(" ORDER BY p.created_at DESC, p.id DESC LIMIT :rows");
        params.put("rows", limit + 1);
        return jdbc.sql(sql.toString()).params(params).query(ProductRepository::row).list();
    }

    Map<UUID, List<Category>> categoriesOf(Collection<UUID> productIds) {
        Map<UUID, List<Category>> byProduct = new HashMap<>();
        jdbc.sql("SELECT pc.product_id, c.id, c.name FROM product_category pc "
                        + "JOIN category c ON c.id = pc.category_id "
                        + "WHERE pc.product_id IN (:ids) ORDER BY lower(c.name), c.id")
                .param("ids", productIds)
                .query(row -> {
                    byProduct.computeIfAbsent(row.getObject("product_id", UUID.class), id -> new ArrayList<>())
                            .add(new Category(row.getObject("id", UUID.class), row.getString("name")));
                });
        return byProduct;
    }

    Map<UUID, List<Image>> imagesOf(Collection<UUID> productIds) {
        Map<UUID, List<Image>> byProduct = new HashMap<>();
        jdbc.sql("SELECT product_id, url, alt FROM product_image WHERE product_id IN (:ids) ORDER BY position")
                .param("ids", productIds)
                .query(row -> {
                    byProduct.computeIfAbsent(row.getObject("product_id", UUID.class), id -> new ArrayList<>())
                            .add(new Image(row.getString("url"), row.getString("alt")));
                });
        return byProduct;
    }

    long insert(UUID id, ProductWrite write) {
        return jdbc.sql("INSERT INTO product (id, name, description, price) VALUES (:id, :name, :description, :price) "
                        + "RETURNING version")
                .param("id", id).param("name", write.name()).param("description", write.description())
                .param("price", write.price()).query(Long.class).single();
    }

    /** Vazio se o produto não existe ou se a versão informada já ficou para trás. */
    Optional<Long> update(UUID id, ProductWrite write) {
        return jdbc.sql("UPDATE product SET name = :name, description = :description, price = :price, "
                        + "version = version + 1, updated_at = now() WHERE id = :id AND version = :version "
                        + "RETURNING version")
                .param("id", id).param("name", write.name()).param("description", write.description())
                .param("price", write.price()).param("version", write.version()).query(Long.class).optional();
    }

    /** Vazio se o produto não existe ou já estava arquivado. */
    Optional<Long> archive(UUID id) {
        return jdbc.sql("UPDATE product SET status = 'ARCHIVED', version = version + 1, updated_at = now() "
                + "WHERE id = :id AND status = 'ACTIVE' RETURNING version")
                .param("id", id).query(Long.class).optional();
    }

    /** Vazio se o produto não existe. */
    Optional<Long> bumpVersion(UUID id) {
        return jdbc.sql("UPDATE product SET version = version + 1, updated_at = now() WHERE id = :id "
                + "RETURNING version").param("id", id).query(Long.class).optional();
    }

    /** Põe a imagem no fim, a não ser que o produto já esteja cheio. */
    boolean appendImage(UUID id, Image image, int max) {
        return jdbc.sql("INSERT INTO product_image (product_id, position, url, alt) "
                        + "SELECT :id, coalesce(max(position) + 1, 0), :url, :alt FROM product_image "
                        + "WHERE product_id = :id HAVING count(*) < :max")
                .param("id", id).param("url", image.url()).param("alt", image.alt()).param("max", max)
                .update() == 1;
    }

    /** Sobe a versão de cada produto da categoria e devolve as novas. */
    Map<UUID, Long> bumpVersionsIn(UUID categoryId) {
        // Trava em ordem de id antes, para duas renomeações com produtos em comum não se travarem.
        List<UUID> ids = jdbc.sql("SELECT p.id FROM product p JOIN product_category pc ON pc.product_id = p.id "
                        + "WHERE pc.category_id = :category ORDER BY p.id FOR NO KEY UPDATE OF p")
                .param("category", categoryId).query(UUID.class).list();
        Map<UUID, Long> versions = new LinkedHashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("UPDATE product SET version = version + 1, updated_at = now() WHERE id IN (:ids) "
                            + "RETURNING id, version")
                    .param("ids", ids)
                    .query(row -> {
                        versions.put(row.getObject("id", UUID.class), row.getLong("version"));
                    });
        }
        return versions;
    }

    /** Uma versão igual ou mais antiga que a guardada não muda nada. */
    void saveAvailability(UUID productId, boolean available, long version) {
        jdbc.sql("""
                INSERT INTO product_availability AS a (product_id, available, version)
                VALUES (:id, :available, :version)
                ON CONFLICT (product_id) DO UPDATE SET available = excluded.available, version = excluded.version
                WHERE a.version < excluded.version
                """)
                .param("id", productId).param("available", available).param("version", version).update();
    }

    void replaceLinks(UUID id, Collection<UUID> categoryIds, List<Image> images) {
        jdbc.sql("DELETE FROM product_category WHERE product_id = :id").param("id", id).update();
        jdbc.sql("DELETE FROM product_image WHERE product_id = :id").param("id", id).update();
        for (UUID categoryId : categoryIds) {
            jdbc.sql("INSERT INTO product_category (product_id, category_id) VALUES (:id, :category)")
                    .param("id", id).param("category", categoryId).update();
        }
        for (int position = 0; position < images.size(); position++) {
            Image image = images.get(position);
            jdbc.sql("INSERT INTO product_image (product_id, position, url, alt) VALUES (:id, :position, :url, :alt)")
                    .param("id", id).param("position", position).param("url", image.url()).param("alt", image.alt())
                    .update();
        }
    }

    private static Row row(ResultSet row, int number) throws SQLException {
        return new Row(row.getObject("id", UUID.class), row.getString("name"), row.getString("description"),
                row.getBigDecimal("price"), ProductStatus.valueOf(row.getString("status")), row.getLong("version"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant(), row.getBoolean("available"));
    }
}

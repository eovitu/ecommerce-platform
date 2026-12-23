package com.ecommerce.catalog;

import com.ecommerce.platform.web.Cursor;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ReviewRepository {

    private static final String COLUMNS = "r.id, r.rating, r.author, r.title, r.body, r.created_at";

    private final JdbcClient jdbc;

    ReviewRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Produto sem avaliação não aparece no mapa. */
    Map<UUID, Rating> ratingsOf(Collection<UUID> productIds) {
        Map<UUID, Rating> byProduct = new HashMap<>();
        jdbc.sql("SELECT product_id, round(avg(rating), 1) AS average, count(*) AS total FROM review "
                        + "WHERE product_id IN (:ids) GROUP BY product_id")
                .param("ids", productIds)
                .query(row -> {
                    byProduct.put(row.getObject("product_id", UUID.class),
                            new Rating(row.getBigDecimal("average"), row.getLong("total")));
                });
        return byProduct;
    }

    /** Quantas avaliações o produto tem em cada nota; nota sem nenhuma não aparece. */
    Map<Integer, Long> countsByRating(UUID productId) {
        Map<Integer, Long> counts = new HashMap<>();
        jdbc.sql("SELECT rating, count(*) AS total FROM review WHERE product_id = :id GROUP BY rating")
                .param("id", productId)
                .query(row -> {
                    counts.put(row.getInt("rating"), row.getLong("total"));
                });
        return counts;
    }

    /** Devolve até limit + 1 linhas, das mais novas para as mais antigas. */
    List<Reviews.Review> page(UUID productId, Cursor after, int limit) {
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM review r WHERE r.product_id = :product");
        Map<String, Object> params = new HashMap<>();
        params.put("product", productId);
        if (after != null) {
            sql.append(" AND (r.created_at, r.id) < (:at, :id)");
            params.put("at", OffsetDateTime.ofInstant(after.at(), ZoneOffset.UTC));
            params.put("id", after.id());
        }
        sql.append(" ORDER BY r.created_at DESC, r.id DESC LIMIT :rows");
        params.put("rows", limit + 1);
        return jdbc.sql(sql.toString()).params(params).query(ReviewRepository::review).list();
    }

    /** Só de produtos ativos, com a primeira foto de cada um. */
    List<Reviews.FeaturedReview> featured(int limit) {
        return jdbc.sql("SELECT " + COLUMNS + ", p.id AS product_id, p.name, i.url, i.alt FROM review r "
                        + "JOIN product p ON p.id = r.product_id AND p.status = 'ACTIVE' "
                        + "LEFT JOIN LATERAL (SELECT url, alt FROM product_image WHERE product_id = p.id "
                        + "ORDER BY position LIMIT 1) i ON true "
                        + "WHERE r.featured ORDER BY r.created_at DESC, r.id DESC LIMIT :rows")
                .param("rows", limit)
                .query((row, number) -> {
                    Reviews.Review review = review(row, number);
                    String url = row.getString("url");
                    Image image = url == null ? null : new Image(url, row.getString("alt"));
                    return new Reviews.FeaturedReview(review.id(), review.rating(), review.author(), review.title(),
                            review.body(), review.createdAt(), new Reviews.ReviewedProduct(
                                    row.getObject("product_id", UUID.class), row.getString("name"), image));
                })
                .list();
    }

    private static Reviews.Review review(ResultSet row, int number) throws SQLException {
        return new Reviews.Review(row.getObject("id", UUID.class), row.getInt("rating"), row.getString("author"),
                row.getString("title"), row.getString("body"),
                row.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}

package com.ecommerce.catalog;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "catalog.seed-demo", havingValue = "true")
class DemoSeed implements ApplicationRunner {

    private static final Map<String, String> CATEGORIES = Map.of(
            "perifericos", "Periféricos",
            "audio", "Áudio",
            "mesa", "Mesa",
            "cabos", "Cabos e energia");

    record Item(String slug, String name, BigDecimal price, String description, List<String> categories,
            List<Image> images) {
    }

    record DemoReview(String product, int rating, String author, String title, String body, int daysAgo,
            boolean featured) {
    }

    private final JdbcClient jdbc;

    private final ProductEvents events;

    private final JsonMapper json;

    private final Resource file;

    private final Resource reviewsFile;

    private final CatalogCache cache;

    DemoSeed(JdbcClient jdbc, ProductEvents events, JsonMapper json,
            @Value("${catalog.seed-file:classpath:demo/products.json}") Resource file,
            @Value("${catalog.seed-reviews-file:classpath:demo/reviews.json}") Resource reviewsFile,
            CatalogCache cache) {
        this.jdbc = jdbc;
        this.events = events;
        this.json = json;
        this.file = file;
        this.reviewsFile = reviewsFile;
        this.cache = cache;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) throws IOException {
        List<Item> items;
        try (InputStream content = file.getInputStream()) {
            items = json.readValue(content, new TypeReference<>() { });
        }
        List<DemoReview> reviews;
        try (InputStream content = reviewsFile.getInputStream()) {
            reviews = json.readValue(content, new TypeReference<>() { });
        }
        seedProducts(items);
        seedReviews(reviews);
    }

    private void seedProducts(List<Item> items) {
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM product)").query(Boolean.class).single()) {
            lockCategories();
            items.forEach(this::complete);
            return;
        }
        CATEGORIES.forEach((slug, name) -> jdbc
                .sql("INSERT INTO category (id, name) VALUES (:id, :name) ON CONFLICT DO NOTHING")
                .param("id", id("category:" + slug)).param("name", name).update());
        lockCategories();
        items.forEach(this::insert);
    }

    private void seedReviews(List<DemoReview> reviews) {
        int inserted = 0;
        for (DemoReview review : reviews) {
            // O SELECT não devolve nada quando o produto não existe.
            inserted += jdbc
                    .sql("INSERT INTO review (id, product_id, rating, author, title, body, featured, created_at) "
                            + "SELECT :id, id, :rating, :author, :title, :body, :featured, "
                            + "now() - make_interval(days => :days) FROM product WHERE id = :product "
                            + "ON CONFLICT DO NOTHING")
                    .param("id", id("review:" + review.product() + ":" + review.author() + ":" + review.title()))
                    .param("product", id("product:" + review.product())).param("rating", review.rating())
                    .param("author", review.author()).param("title", review.title()).param("body", review.body())
                    .param("featured", review.featured()).param("days", review.daysAgo()).update();
        }
        if (inserted > 0) {
            // Avaliação não gera evento. Só depois do commit, senão uma leitura traria de volta o valor sem nota.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cache.invalidateAll();
                }
            });
        }
    }

    /** Mesmo lock das gravações pela API, para uma renomeação não deixar um evento com o nome antigo. */
    private void lockCategories() {
        jdbc.sql("SELECT id FROM category ORDER BY id FOR SHARE").query(UUID.class).list();
    }

    private void insert(Item item) {
        UUID id = id("product:" + item.slug());
        Optional<Long> version = jdbc
                .sql("INSERT INTO product (id, name, description, price) VALUES (:id, :name, :description, :price) "
                        + "ON CONFLICT DO NOTHING RETURNING version")
                .param("id", id).param("name", item.name()).param("description", item.description())
                .param("price", item.price()).query(Long.class).optional();
        if (version.isEmpty()) {
            return;
        }
        // Pelo nome, porque uma categoria criada antes do seed pode ter o mesmo nome com outro id.
        item.categories().forEach(slug -> jdbc
                .sql("INSERT INTO product_category (product_id, category_id) "
                        + "SELECT :id, id FROM category WHERE lower(btrim(name)) = lower(:name) "
                        + "ON CONFLICT DO NOTHING")
                .param("id", id).param("name", CATEGORIES.getOrDefault(slug, slug)).update());
        addImages(id, item);
        events.publish(ProductEvents.UPSERTED, Map.of(id, version.get()));
    }

    /** Um banco antigo ganha as fotos; produto que já foi alterado fica como está. */
    private void complete(Item item) {
        if (item.images().isEmpty()) {
            return;
        }
        UUID id = id("product:" + item.slug());
        Optional<Long> version = jdbc
                .sql("UPDATE product SET description = :description, version = 1, updated_at = now() "
                        + "WHERE id = :id AND version = 0 "
                        + "AND NOT EXISTS (SELECT 1 FROM product_image WHERE product_id = :id) RETURNING version")
                .param("id", id).param("description", item.description()).query(Long.class).optional();
        if (version.isPresent()) {
            addImages(id, item);
            events.publish(ProductEvents.UPSERTED, Map.of(id, version.get()));
        }
    }

    private void addImages(UUID id, Item item) {
        for (int position = 0; position < item.images().size(); position++) {
            Image image = item.images().get(position);
            jdbc.sql("INSERT INTO product_image (product_id, position, url, alt) VALUES (:id, :position, :url, :alt)")
                    .param("id", id).param("position", position).param("url", image.url()).param("alt", image.alt())
                    .update();
        }
    }

    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
    }
}

package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.ecommerce.platform.test.EventContract;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Testcontainers
@Timeout(60)
class EventsMigrationTest {

    @Container
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7-alpine");

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void writesOneValidEventForEachProductThatAlreadyExists() throws Exception {
        var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword());
        var jdbc = JdbcClient.create(dataSource);
        Flyway.configure().dataSource(dataSource).target("1").load().migrate();
        UUID desk = UUID.randomUUID();
        UUID audio = UUID.randomUUID();
        jdbc.sql("INSERT INTO category (id, name) VALUES (:desk, 'Mesa'), (:audio, 'Áudio')")
                .param("desk", desk).param("audio", audio).update();
        UUID withImages = insert(jdbc, "Com imagens", "349.9", "ACTIVE", 3);
        UUID withoutImages = insert(jdbc, "Sem imagens", "9999999999.99", "ACTIVE", 0);
        UUID archived = insert(jdbc, "Arquivado \"antigo\"", "5", "ARCHIVED", 8);
        for (UUID product : List.of(withImages, withoutImages, archived)) {
            jdbc.sql("INSERT INTO product_category (product_id, category_id) VALUES (:id, :category)")
                    .param("id", product).param("category", desk).update();
        }
        jdbc.sql("INSERT INTO product_category (product_id, category_id) VALUES (:id, :category)")
                .param("id", withImages).param("category", audio).update();
        jdbc.sql("INSERT INTO product_image (product_id, position, url, alt) "
                        + "VALUES (:id, 1, '/media/b', 'Lado'), (:id, 0, '/media/a', 'Frente')")
                .param("id", withImages).update();

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.sql("SELECT count(*) FROM outbox_event").query(Integer.class).single()).isEqualTo(3);
        JsonNode first = event(jdbc, withImages, "product.upserted");
        assertThat(first.get("aggregateVersion").asLong()).isEqualTo(3);
        assertThat(first.get("data").get("price").asString()).isEqualTo("349.90");
        assertThat(first.get("data").get("createdAt").asString()).isEqualTo("2026-03-04T12:06:07.000008Z");
        assertThat(first.get("data").get("categories")).isEqualTo(json.readTree("""
                [{"id":"%s","name":"Mesa"},{"id":"%s","name":"Áudio"}]""".formatted(desk, audio)));
        assertThat(first.get("data").get("images")).isEqualTo(json.readTree("""
                [{"url":"/media/a","alt":"Frente"},{"url":"/media/b","alt":"Lado"}]"""));
        JsonNode second = event(jdbc, withoutImages, "product.upserted");
        assertThat(second.get("data").get("price").asString()).isEqualTo("9999999999.99");
        assertThat(second.get("data").get("images").size()).isZero();
        JsonNode third = event(jdbc, archived, "product.archived");
        assertThat(third.get("data").get("status").asString()).isEqualTo("ARCHIVED");
        assertThat(third.get("data").get("price").asString()).isEqualTo("5.00");
    }

    private static UUID insert(JdbcClient jdbc, String name, String price, String status, long version) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO product (id, name, description, price, status, version, created_at) "
                        + "VALUES (:id, :name, 'Descrição', CAST(:price AS numeric), :status, :version, "
                        + "TIMESTAMPTZ '2026-03-04 09:06:07.000008-03')")
                .param("id", id).param("name", name).param("price", price).param("status", status)
                .param("version", version).update();
        return id;
    }

    private JsonNode event(JdbcClient jdbc, UUID product, String type) throws Exception {
        var row = jdbc.sql("SELECT id::text AS id, type, aggregatetype, payload::text AS payload FROM outbox_event "
                        + "WHERE aggregateid = :id")
                .param("id", product.toString()).query().singleRow();
        assertThat(row.get("type")).isEqualTo(type);
        assertThat(row.get("aggregatetype")).isEqualTo("catalog.product");
        String payload = (String) row.get("payload");
        EventContract.verify(type, payload);
        JsonNode node = json.readTree(payload);
        assertThat(node.get("eventId").asString()).isEqualTo(row.get("id"));
        assertThat(node.get("eventType").asString()).isEqualTo(type);
        assertThat(node.get("aggregateId").asString()).isEqualTo(product.toString());
        return node;
    }
}

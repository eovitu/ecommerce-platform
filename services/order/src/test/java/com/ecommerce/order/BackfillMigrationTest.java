package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ecommerce.platform.test.EventContract;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Timeout(120)
class BackfillMigrationTest {

    @Test
    void existingStockGetsOneAvailabilityEventThatFollowsTheContract() throws Exception {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7-alpine")) {
            postgres.start();
            var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                    postgres.getPassword());
            var db = JdbcClient.create(dataSource);
            Flyway.configure().dataSource(dataSource).target("1").load().migrate();
            UUID free = insert(db, 5, 2);
            UUID reserved = insert(db, 2, 2);
            UUID empty = insert(db, 0, 0);

            Flyway.configure().dataSource(dataSource).load().migrate();

            assertEquals(3, db.sql("SELECT count(*) FROM outbox_event").query(Integer.class).single());
            for (var expected : List.of(List.of(free, true), List.of(reserved, false), List.of(empty, false))) {
                var row = db.sql("""
                        SELECT id::text || '|' || aggregatetype || '|' || type || '|' || payload::text
                        FROM outbox_event WHERE aggregateid = :id
                        """).param("id", expected.get(0).toString()).query(String.class).single().split("\\|", 4);
                EventContract.verify("stock.availability_changed", row[3]);
                JsonNode payload = JsonMapper.builder().build().readTree(row[3]);
                assertEquals(row[0], payload.get("eventId").asString());
                assertEquals("order.stock", row[1]);
                assertEquals("stock.availability_changed", row[2]);
                assertEquals(expected.get(0).toString(), payload.get("aggregateId").asString());
                assertEquals(0, payload.get("aggregateVersion").asInt());
                assertEquals(expected.get(1), payload.get("data").get("available").asBoolean());
            }
        }
    }

    private static UUID insert(JdbcClient db, int total, int reserved) {
        UUID id = UUID.randomUUID();
        db.sql("INSERT INTO stock (product_id, total_quantity, reserved_quantity) VALUES (:id, :total, :reserved)")
                .param("id", id).param("total", total).param("reserved", reserved).update();
        return id;
    }
}

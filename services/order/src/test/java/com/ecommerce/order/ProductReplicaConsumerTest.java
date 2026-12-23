package com.ecommerce.order;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ecommerce.platform.test.EventContract;
import com.ecommerce.platform.test.KafkaTestConfiguration;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.node.ObjectNode;

@TestPropertySource(properties = "spring.kafka.listener.auto-startup=true")
@Import(KafkaTestConfiguration.class)
@DirtiesContext
class ProductReplicaConsumerTest extends IntegrationTest {

    private static final UUID KEYBOARD = UUID.fromString("0b8f7c52-5a0e-3c55-9d5e-0d5f1a4b7c01");

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Test
    void appliesTheExamplesAndCheckoutFollowsTheReplica() throws Exception {
        db.sql("INSERT INTO stock (product_id, total_quantity) VALUES (:id, 5)").param("id", KEYBOARD).update();

        publish(EventContract.example("product.upserted"));
        awaitVersion(KEYBOARD, 7);

        assertEquals("Teclado mecânico|349.90|ACTIVE|/media/teclado.webp", row(KEYBOARD));
        UUID user = UUID.randomUUID();
        assertEquals(201, checkout(user, key(), cart(item(KEYBOARD, 1, "349.90"))).status());

        publish(EventContract.example("product.archived"));
        awaitVersion(KEYBOARD, 8);

        assertEquals("Teclado mecânico|349.90|ARCHIVED|/media/teclado.webp", row(KEYBOARD));
        assertEquals("PRODUCT_UNAVAILABLE", checkout(user, key(), cart(item(KEYBOARD, 1, "349.90"))).code());
    }

    @Test
    void ignoresAnOlderOrEqualVersionEvenWithANewEventId() throws Exception {
        publish(change(7, "349.90", "Primeiro"));
        publish(change(7, "1.00", "Mesma versão"));
        publish(change(6, "2.00", "Anterior"));
        UUID marker = UUID.randomUUID();
        ObjectNode last = change(1, "3.00", "Marcador");
        last.put("aggregateId", marker.toString());
        ((ObjectNode) last.get("data")).putArray("images");
        kafka.send("catalog.product.v1", KEYBOARD.toString(), last.toString()).get();
        awaitVersion(marker, 1);

        assertEquals("Primeiro|349.90|ACTIVE|/media/teclado.webp", row(KEYBOARD));
        assertEquals("Marcador|3.00|ACTIVE|", row(marker));
        assertEquals(4, count("processed_event"));
    }

    private ObjectNode change(long version, String price, String name) throws Exception {
        ObjectNode event = (ObjectNode) JSON.readTree(EventContract.example("product.upserted"));
        event.put("eventId", UUID.randomUUID().toString()).put("aggregateVersion", version);
        ((ObjectNode) event.get("data")).put("price", price).put("name", name);
        return event;
    }

    private void publish(Object event) throws Exception {
        kafka.send("catalog.product.v1", KEYBOARD.toString(), event.toString()).get();
    }

    private void awaitVersion(UUID product, long version) {
        await().atMost(Duration.ofSeconds(60)).until(() -> db
                .sql("SELECT count(*) FROM product_replica WHERE product_id = :id AND version = :version")
                .param("id", product).param("version", version).query(Integer.class).single() == 1);
    }

    private String row(UUID product) {
        return db.sql("""
                SELECT name || '|' || price || '|' || status || '|' || coalesce(image_url, '')
                FROM product_replica WHERE product_id = :id
                """).param("id", product).query(String.class).single();
    }
}

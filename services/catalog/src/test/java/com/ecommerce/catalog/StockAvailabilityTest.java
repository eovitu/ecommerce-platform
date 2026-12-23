package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.ecommerce.platform.test.EventContract;
import com.ecommerce.platform.test.KafkaTestConfiguration;
import java.time.Duration;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.node.ObjectNode;

@TestPropertySource(properties = "spring.kafka.listener.auto-startup=true")
@Import({KafkaTestConfiguration.class, StockAvailabilityTest.Topic.class})
@Timeout(60)
class StockAvailabilityTest extends ApiTest {

    private static final String TOPIC = "order.stock.v1";
    private static final String EXAMPLE_PRODUCT = "0b8f7c52-5a0e-3c55-9d5e-0d5f1a4b7c01";

    @TestConfiguration(proxyBeanMethods = false)
    static class Topic {

        @Bean
        NewTopic stockTopic() {
            return TopicBuilder.name(TOPIC).partitions(3).build();
        }
    }

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Test
    void appliesTheExampleAndIgnoresVersionsThatAreNotNewer() throws Exception {
        String desk = category("Mesa");
        insertExampleProduct(desk);
        assertAvailable(false);

        send(event(11, true));
        awaitStored(EXAMPLE_PRODUCT, 11);
        assertAvailable(true);

        send(EventContract.example("stock.availability_changed"));
        awaitStored(EXAMPLE_PRODUCT, 12);
        assertAvailable(false);

        send(event(12, true));
        send(event(3, true));
        // Mesma chave, mesma partição: quando o marcador chegar, os anteriores já foram tratados.
        String marker = UUID.randomUUID().toString();
        send(event(1, true).replace(EXAMPLE_PRODUCT, marker));
        awaitStored(marker, 1);
        assertAvailable(false);
        assertThat(jdbc.sql("SELECT count(*) FROM processed_event").query(Integer.class).single()).isEqualTo(5);
    }

    private void insertExampleProduct(String categoryId) {
        jdbc.sql("INSERT INTO product (id, name, description, price) VALUES (:id, 'Teclado', 'Descrição', 10)")
                .param("id", UUID.fromString(EXAMPLE_PRODUCT)).update();
        jdbc.sql("INSERT INTO product_category (product_id, category_id) VALUES (:id, :category)")
                .param("id", UUID.fromString(EXAMPLE_PRODUCT)).param("category", UUID.fromString(categoryId))
                .update();
    }

    private void assertAvailable(boolean expected) throws Exception {
        for (String url : new String[] {PRODUCTS, ADMIN_PRODUCTS}) {
            assertThat(fetch(url).get("items").get(0).get("available").asBoolean()).isEqualTo(expected);
            assertThat(fetch(url + "/" + EXAMPLE_PRODUCT).get("available").asBoolean()).isEqualTo(expected);
        }
    }

    private String event(long version, boolean available) throws Exception {
        ObjectNode event = (ObjectNode) json.readTree(EventContract.example("stock.availability_changed"));
        event.put("eventId", UUID.randomUUID().toString());
        event.put("aggregateVersion", version);
        ((ObjectNode) event.get("data")).put("available", available);
        return json.writeValueAsString(event);
    }

    private void send(String event) {
        kafka.send(TOPIC, EXAMPLE_PRODUCT, event);
    }

    private void awaitStored(String productId, long version) {
        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc
                .sql("SELECT count(*) FROM product_availability WHERE product_id = :id AND version = :version")
                .param("id", UUID.fromString(productId)).param("version", version)
                .query(Integer.class).single() == 1);
    }
}

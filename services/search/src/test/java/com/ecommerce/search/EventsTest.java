package com.ecommerce.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.ecommerce.platform.events.EventCleanup;
import com.ecommerce.platform.test.EventContract;
import com.ecommerce.platform.test.KafkaTestConfiguration;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@TestPropertySource(properties = {"spring.kafka.listener.auto-startup=true", "platform.events.retry-interval=10ms"})
@Import({KafkaTestConfiguration.class, EventsTest.Topics.class})
class EventsTest extends SearchTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Topics {

        @Bean
        KafkaAdmin.NewTopics topics() {
            return new KafkaAdmin.NewTopics(TopicBuilder.name("catalog.product.v1").partitions(3).build(),
                    TopicBuilder.name("order.stock.v1").partitions(3).build(),
                    TopicBuilder.name("order.order.v1").partitions(3).build(),
                    TopicBuilder.name("catalog.product.v1.search.dlt").partitions(3).build());
        }
    }

    @Autowired
    KafkaTemplate<String, String> kafka;
    @Autowired
    EventCleanup cleanup;

    @Test
    void theContractExamplesFillTheIndexOnceEach() throws Exception {
        JsonNode product = json.readTree(EventContract.example("product.upserted"));
        String id = product.get("aggregateId").asString();
        ObjectNode stock = (ObjectNode) json.readTree(EventContract.example("stock.availability_changed"));
        stock.put("aggregateId", id);
        ((ObjectNode) stock.get("data")).put("available", true);
        ObjectNode paid = (ObjectNode) json.readTree(EventContract.example("order.paid"));
        ((ObjectNode) paid.at("/data/items/0")).put("productId", id).put("quantity", 2);

        // Inválido e na frente: vai para o dead letter topic e os outros passam.
        kafka.send("catalog.product.v1", id, EventContract.example("product.upserted").replaceFirst("\"price\": *\"", "$0x"));
        for (int i = 0; i < 2; i++) {
            kafka.send("catalog.product.v1", id, json.writeValueAsString(product));
            kafka.send("order.stock.v1", id, json.writeValueAsString(stock));
            kafka.send("order.order.v1", "pedido", json.writeValueAsString(paid));
        }
        kafka.send("order.order.v1", "pedido", EventContract.example("order.created"));
        String last = UUID.randomUUID().toString();
        kafka.send("order.order.v1", "pedido", json.writeValueAsString(paid.put("eventId", last)));

        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(db.sql(
                "SELECT sold || ' ' || available || ' ' || (data->>'price') FROM product WHERE id = :id")
                .param("id", UUID.fromString(id)).query(String.class).optional())
                .contains("4 true " + product.at("/data/price").asString()));
        drain();
        assertThat(fetch("/api/v1/search").at("/items/0/id").asString()).isEqualTo(id);
        cleanup.run();
    }
}

package com.ecommerce.search;

import com.ecommerce.platform.events.Event;
import com.ecommerce.platform.events.EventProcessor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Os eventos só mexem no banco. O Elasticsearch fora do ar não atrasa o Kafka nem gera dead letter. */
@Component
class ProductListener {

    private final EventProcessor events;
    private final ProductStore products;

    ProductListener(EventProcessor events, ProductStore products) {
        this.events = events;
        this.products = products;
    }

    @KafkaListener(topics = "catalog.product.v1")
    void product(ConsumerRecord<String, String> record) {
        Consumer<Event> save = this::save;
        events.process(record, Map.of("product.upserted", save, "product.archived", save));
    }

    @KafkaListener(topics = "order.stock.v1")
    void stock(ConsumerRecord<String, String> record) {
        events.process(record, Map.of("stock.availability_changed", event -> products.saveAvailability(
                UUID.fromString(event.aggregateId()), event.aggregateVersion(),
                event.data().required("available").booleanValue())));
    }

    @KafkaListener(topics = "order.order.v1")
    void order(ConsumerRecord<String, String> record) {
        events.process(record, Map.of("order.paid", event -> {
            // Em ordem de id, para dois pedidos com os mesmos produtos não se travarem.
            Map<UUID, Long> sold = new TreeMap<>();
            for (JsonNode item : event.data().required("items")) {
                sold.merge(UUID.fromString(item.required("productId").asString()),
                        item.required("quantity").longValue(), Long::sum);
            }
            sold.forEach(products::addSold);
        }));
    }

    /** Confere aqui tudo o que o índice vai usar: um evento com defeito para no dead letter topic, não no worker. */
    private void save(Event event) {
        JsonNode data = event.data();
        data.required("name").stringValue();
        data.required("description").stringValue();
        new BigDecimal(data.required("price").stringValue()).setScale(2).movePointRight(2).longValueExact();
        Instant.parse(data.required("createdAt").stringValue());
        if (!Set.of("ACTIVE", "ARCHIVED").contains(data.required("status").stringValue())) {
            throw new IllegalArgumentException("unknown product status");
        }
        for (JsonNode category : data.required("categories")) {
            UUID.fromString(category.required("id").stringValue());
            category.required("name").stringValue();
        }
        for (JsonNode image : data.required("images")) {
            image.required("url").stringValue();
        }
        products.saveProduct(UUID.fromString(event.aggregateId()), event.aggregateVersion(), data);
    }
}

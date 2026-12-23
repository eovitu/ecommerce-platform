package com.ecommerce.catalog;

import com.ecommerce.platform.events.Event;
import com.ecommerce.platform.events.EventProcessor;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class StockListener {

    private final EventProcessor events;
    private final ProductRepository products;
    private final CatalogCache cache;

    StockListener(EventProcessor events, ProductRepository products, CatalogCache cache) {
        this.events = events;
        this.products = products;
        this.cache = cache;
    }

    @KafkaListener(topics = "order.stock.v1")
    void on(ConsumerRecord<String, String> record) {
        events.process(record, Map.of("stock.availability_changed", this::availabilityChanged));
        // Depois do commit: antes dele, uma leitura traria o valor antigo de volta para o cache.
        if (record.key() != null) {
            cache.invalidate(record.key());
        }
    }

    private void availabilityChanged(Event event) {
        products.saveAvailability(UUID.fromString(event.aggregateId()),
                event.data().required("available").booleanValue(), event.aggregateVersion());
    }
}

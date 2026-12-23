package com.ecommerce.order;

import com.ecommerce.platform.events.Event;
import com.ecommerce.platform.events.EventProcessor;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Cópia local dos produtos, alimentada pelos eventos do catálogo. */
@Component
public class ProductReplica {

    public record Product(UUID id, String name, BigDecimal price, String status, String imageUrl) {

        public boolean archived() {
            return !"ACTIVE".equals(status);
        }
    }

    private final JdbcClient db;
    private final EventProcessor events;

    public ProductReplica(JdbcClient db, EventProcessor events) {
        this.db = db;
        this.events = events;
    }

    /** Produtos desconhecidos ficam fora do mapa. */
    public Map<UUID, Product> products(Collection<UUID> ids) {
        return db.sql("SELECT * FROM product_replica WHERE product_id IN (:ids)").param("ids", ids)
                .query((rs, n) -> new Product(rs.getObject("product_id", UUID.class), rs.getString("name"),
                        rs.getBigDecimal("price"), rs.getString("status"), rs.getString("image_url")))
                .list().stream().collect(Collectors.toMap(Product::id, Function.identity()));
    }

    @KafkaListener(topics = "catalog.product.v1")
    void on(ConsumerRecord<String, String> record) {
        Consumer<Event> save = this::save;
        events.process(record, Map.of("product.upserted", save, "product.archived", save));
    }

    private void save(Event event) {
        JsonNode data = event.data();
        JsonNode image = data.required("images").path(0);
        db.sql("""
                        INSERT INTO product_replica (product_id, name, price, status, image_url, version, updated_at)
                        VALUES (:id, :name, :price, :status, :image, :version, now())
                        ON CONFLICT (product_id) DO UPDATE
                        SET name = EXCLUDED.name, price = EXCLUDED.price, status = EXCLUDED.status,
                            image_url = EXCLUDED.image_url, version = EXCLUDED.version, updated_at = now()
                        WHERE product_replica.version < EXCLUDED.version
                        """)
                .param("id", UUID.fromString(event.aggregateId()))
                .param("name", data.required("name").asString())
                // setScale sem arredondamento: um preço com mais de 2 casas é evento inválido.
                .param("price", new BigDecimal(data.required("price").asString()).setScale(2))
                .param("status", data.required("status").asString())
                .param("image", image.isMissingNode() ? null : image.required("url").asString())
                .param("version", event.aggregateVersion())
                .update();
    }
}

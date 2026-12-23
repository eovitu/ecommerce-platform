package com.ecommerce.catalog;

import com.ecommerce.platform.events.Outbox;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class ProductEvents {

    static final String UPSERTED = "product.upserted";
    static final String ARCHIVED = "product.archived";

    private record Data(
            String name,
            String description,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price,
            ProductStatus status,
            List<Category> categories,
            List<Image> images,
            Instant createdAt) {
    }

    private final ProductRepository products;
    private final Outbox outbox;

    ProductEvents(ProductRepository products, Outbox outbox) {
        this.products = products;
        this.outbox = outbox;
    }

    /**
     * Um evento por produto, com o estado lido depois da gravação. As versões são as devolvidas por quem
     * gravou, e a chamada precisa estar na mesma transação.
     */
    void publish(String eventType, Map<UUID, Long> versions) {
        if (versions.isEmpty()) {
            return;
        }
        Map<UUID, List<Category>> categories = products.categoriesOf(versions.keySet());
        Map<UUID, List<Image>> images = products.imagesOf(versions.keySet());
        for (ProductRepository.Row row : products.findAll(versions.keySet())) {
            outbox.append("catalog.product", row.id().toString(), eventType, versions.get(row.id()),
                    new Data(row.name(), row.description(), row.price(), row.status(),
                            categories.getOrDefault(row.id(), List.of()), images.getOrDefault(row.id(), List.of()),
                            row.createdAt()));
        }
    }
}

package com.ecommerce.order;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** name, imageUrl e price vêm da réplica e são nulos se o produto ainda não chegou por evento. */
public record StockItem(UUID productId, @Nullable String name, @Nullable String imageUrl,
        @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") @Nullable BigDecimal price,
        int totalQuantity, int reservedQuantity, int availableQuantity) {
}

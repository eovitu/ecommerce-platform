package com.ecommerce.catalog;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record ProductResponse(
        UUID id,
        String name,
        String description,
        @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string", example = "349.90") BigDecimal price,
        ProductStatus status,
        long version,
        List<Category> categories,
        List<Image> images,
        Instant createdAt,
        Instant updatedAt,
        boolean available,
        @Nullable Rating rating) {
}

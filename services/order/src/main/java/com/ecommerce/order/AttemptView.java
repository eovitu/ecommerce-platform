package com.ecommerce.order;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record AttemptView(UUID id, String method, String scenario, String status, Instant createdAt,
        @Nullable Instant processedAt) {
}

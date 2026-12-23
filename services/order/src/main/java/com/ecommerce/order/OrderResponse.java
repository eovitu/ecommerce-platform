package com.ecommerce.order;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(UUID id, OrderStatus status,
        @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal total,
        Instant expiresAt, Instant serverTime, Instant createdAt, List<OrderItemResponse> items, PaymentView payment) {

    OrderResponse withServerTime(Instant now) {
        return new OrderResponse(id, status, total, expiresAt, now, createdAt, items, payment);
    }
}

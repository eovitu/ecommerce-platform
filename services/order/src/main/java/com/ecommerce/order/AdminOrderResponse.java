package com.ecommerce.order;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Pedido visto pelo admin. Tipo separado do OrderResponse para o cliente nunca receber customer, nem pela
 * resposta guardada na idempotência.
 */
public record AdminOrderResponse(UUID id, OrderStatus status,
        @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal total,
        Instant expiresAt, Instant serverTime, Instant createdAt, List<OrderItemResponse> items, PaymentView payment,
        OrderCustomer customer) {

    static AdminOrderResponse of(OrderResponse order, OrderCustomer customer) {
        return new AdminOrderResponse(order.id(), order.status(), order.total(), order.expiresAt(),
                order.serverTime(), order.createdAt(), order.items(), order.payment(), customer);
    }
}

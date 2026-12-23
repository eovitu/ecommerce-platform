package com.ecommerce.order;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record SalesResponse(LocalDate from, LocalDate to,
        @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal revenue,
        long orders,
        @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal averageTicket,
        SalesTotals previous, List<SalesDay> daily, List<SalesProduct> topProducts, List<SalesStatus> byStatus) {

    public record SalesTotals(
            @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal revenue,
            long orders,
            @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal averageTicket) {
    }

    public record SalesDay(LocalDate date,
            @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal revenue, long orders) {
    }

    public record SalesProduct(UUID productId, String name, @Nullable String imageUrl, long quantity,
            @JsonFormat(shape = JsonFormat.Shape.STRING) @Schema(type = "string") BigDecimal revenue) {
    }

    public record SalesStatus(OrderStatus status, long count) {
    }
}

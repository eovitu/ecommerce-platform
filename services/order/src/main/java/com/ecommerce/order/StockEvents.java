package com.ecommerce.order;

import com.ecommerce.platform.events.Outbox;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class StockEvents {

    private final Outbox outbox;

    public StockEvents(Outbox outbox) {
        this.outbox = outbox;
    }

    /** Chamar na transação que criou a linha de estoque ou fez o disponível cruzar o zero. */
    public void availabilityChanged(UUID productId, long version, boolean available) {
        outbox.append("order.stock", productId.toString(), "stock.availability_changed", version,
                Map.of("available", available));
    }
}

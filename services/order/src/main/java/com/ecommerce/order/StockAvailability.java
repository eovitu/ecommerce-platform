package com.ecommerce.order;

import java.util.UUID;

public record StockAvailability(UUID productId, String status) {
}

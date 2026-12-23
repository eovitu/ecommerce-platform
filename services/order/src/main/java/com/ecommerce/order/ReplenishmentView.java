package com.ecommerce.order;

import java.time.Instant;
import java.util.UUID;

public record ReplenishmentView(UUID id, int quantity, String reason, UUID actorId, Instant createdAt) {
}

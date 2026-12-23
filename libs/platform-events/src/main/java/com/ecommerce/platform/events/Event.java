package com.ecommerce.platform.events;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public record Event(UUID eventId, String eventType, Instant occurredAt, String aggregateId, long aggregateVersion,
        JsonNode data) {
}

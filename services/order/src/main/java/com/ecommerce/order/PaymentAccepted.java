package com.ecommerce.order;

import java.util.UUID;

public record PaymentAccepted(UUID attemptId, String status) {
}

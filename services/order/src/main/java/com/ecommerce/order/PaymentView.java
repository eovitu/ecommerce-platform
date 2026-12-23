package com.ecommerce.order;

import org.jspecify.annotations.Nullable;

public record PaymentView(String status, @Nullable AttemptView lastAttempt) {
}

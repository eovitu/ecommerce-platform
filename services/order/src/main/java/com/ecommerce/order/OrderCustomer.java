package com.ecommerce.order;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Nome no momento da compra. Nulo quando o token não trazia nome. */
public record OrderCustomer(UUID id, @Nullable String name) {
}

package com.ecommerce.order;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("orders")
public record OrderProperties(int maxUnitsPerProduct, int maxActivePerUser, Duration reservationDuration,
        boolean lockEnabled) {
}

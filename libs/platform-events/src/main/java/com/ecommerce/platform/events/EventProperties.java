package com.ecommerce.platform.events;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("platform.events")
public record EventProperties(@DefaultValue("1s") Duration retryInterval) {
}

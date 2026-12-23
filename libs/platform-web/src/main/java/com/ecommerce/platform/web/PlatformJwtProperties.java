package com.ecommerce.platform.web;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("platform.jwt")
public record PlatformJwtProperties(String jwkSetUri, String issuer, String audience) {
}

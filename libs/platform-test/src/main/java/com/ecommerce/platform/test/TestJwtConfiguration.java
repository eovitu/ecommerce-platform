package com.ecommerce.platform.test;

import com.ecommerce.platform.web.PlatformJwt;
import com.ecommerce.platform.web.PlatformJwtProperties;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.JwtDecoder;

@TestConfiguration(proxyBeanMethods = false)
public class TestJwtConfiguration {

    @Bean
    JwtDecoder testJwtDecoder() {
        return PlatformJwt.decoder(new ImmutableJWKSet<>(TestTokens.jwks()),
                new PlatformJwtProperties(null, TestTokens.ISSUER, TestTokens.AUDIENCE));
    }
}

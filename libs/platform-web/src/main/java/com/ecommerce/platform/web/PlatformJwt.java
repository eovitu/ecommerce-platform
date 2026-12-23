package com.ecommerce.platform.web;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.jwk.source.RateLimitReachedException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.Assert;

public final class PlatformJwt {

    private static final Duration KEYS_USABLE_WHILE_IDENTITY_IS_DOWN = Duration.ofHours(4);

    private PlatformJwt() {
    }

    public static JwtDecoder remoteDecoder(PlatformJwtProperties properties) {
        Assert.hasText(properties.jwkSetUri(), "platform.jwt.jwk-set-uri is required");
        try {
            JWKSource<SecurityContext> keys = JWKSourceBuilder
                    .create(URI.create(properties.jwkSetUri()).toURL())
                    .retrying(true)
                    .outageTolerant(KEYS_USABLE_WHILE_IDENTITY_IS_DOWN.toMillis())
                    .build();
            return decoder(refusingUnknownKeys(keys), properties);
        } catch (java.net.MalformedURLException exception) {
            throw new IllegalArgumentException("platform.jwt.jwk-set-uri is invalid", exception);
        }
    }

    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, PlatformJwtProperties properties) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
        // Os validadores do Spring abaixo cuidam das claims.
        processor.setJWTClaimsSetVerifier((claims, context) -> { });
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(validator(properties));
        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> validator(PlatformJwtProperties properties) {
        Assert.hasText(properties.issuer(), "platform.jwt.issuer is required");
        Assert.hasText(properties.audience(), "platform.jwt.audience is required");
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ofSeconds(5)),
                new JwtClaimValidator<>(JwtClaimNames.EXP, exp -> exp != null),
                new JwtIssuerValidator(properties.issuer()),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        audience -> audience != null && audience.contains(properties.audience())));
    }

    /**
     * A busca de chaves tem limite, e um kid inventado a cada requisição o esgota. Com chaves em cache, o kid
     * é desconhecido e o token é recusado; sem nenhuma chave, a falha segue adiante e vira 503.
     */
    private static JWKSource<SecurityContext> refusingUnknownKeys(JWKSource<SecurityContext> keys) {
        JWKSelector any = new JWKSelector(new JWKMatcher.Builder().build());
        return (selector, context) -> {
            try {
                return keys.get(selector, context);
            } catch (RateLimitReachedException limited) {
                keys.get(any, context);
                return List.of();
            }
        };
    }
}

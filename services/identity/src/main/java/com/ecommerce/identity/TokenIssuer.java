package com.ecommerce.identity;

import com.ecommerce.platform.web.PlatformJwtProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class TokenIssuer {

    static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofMinutes(5);

    private final SigningKey key;
    private final PlatformJwtProperties properties;

    TokenIssuer(SigningKey key, PlatformJwtProperties properties) {
        this.key = key;
        this.properties = properties;
    }

    String accessToken(User user, UUID sessionId) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(properties.issuer())
                .audience(properties.audience())
                .subject(user.id().toString())
                .claim("name", user.name())
                .claim("roles", List.of(user.role().name()))
                .claim("sid", sessionId.toString())
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ACCESS_TOKEN_LIFETIME)))
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.jwk().getKeyID()).build(), claims);
        try {
            jwt.sign(new RSASSASigner(key.jwk()));
        } catch (JOSEException exception) {
            throw new IllegalStateException("Cannot sign the access token", exception);
        }
        return jwt.serialize();
    }
}

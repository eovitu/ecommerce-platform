package com.ecommerce.gateway;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

final class Tokens {

    static final String ISSUER = "https://identity.test";
    static final String AUDIENCE = "ecommerce-api";
    private static final RSAKey KEY = key();
    private static final RSAKey FOREIGN = key();

    private Tokens() {
    }

    static String jwks() {
        return new JWKSet(KEY.toPublicJWK()).toString();
    }

    static String user() {
        return token(KEY, "USER", ISSUER, AUDIENCE, 300L);
    }

    static String admin() {
        return token(KEY, "ADMIN", ISSUER, AUDIENCE, 300L);
    }

    static String expired() {
        return token(KEY, "USER", ISSUER, AUDIENCE, -60L);
    }

    static String withoutExpiry() {
        return token(KEY, "USER", ISSUER, AUDIENCE, null);
    }

    static String foreignKey() {
        return token(FOREIGN, "ADMIN", ISSUER, AUDIENCE, 300L);
    }

    /** Assinado por uma chave que o JWKS não conhece. */
    static String unknownKey() {
        try {
            return token(new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate(),
                    "ADMIN", ISSUER, AUDIENCE, 300L);
        } catch (JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }

    static String wrongAudience() {
        return token(KEY, "USER", ISSUER, "other", 300L);
    }

    static String wrongIssuer() {
        return token(KEY, "USER", "https://other.test", AUDIENCE, 300L);
    }

    private static String token(RSAKey key, String role, String issuer, String audience, Long lifetimeSeconds) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(issuer).audience(audience).subject(UUID.randomUUID().toString())
                .claim("roles", List.of(role))
                .issueTime(Date.from(now.minusSeconds(120)));
        if (lifetimeSeconds != null) {
            claims.expirationTime(Date.from(now.plusSeconds(lifetimeSeconds)));
        }
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException exception) {
            throw new IllegalStateException(exception);
        }
        return jwt.serialize();
    }

    /** As duas chaves têm o mesmo kid, então só a assinatura denuncia a estranha. */
    private static RSAKey key() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }
}

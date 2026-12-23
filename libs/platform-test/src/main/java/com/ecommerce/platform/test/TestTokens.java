package com.ecommerce.platform.test;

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

public final class TestTokens {

    public static final String ISSUER = "https://identity.test";
    public static final String AUDIENCE = "ecommerce-api";
    private static final RSAKey KEY = key("test");
    private static final RSAKey FOREIGN = key("test");

    private TestTokens() {
    }

    public static JWKSet jwks() {
        return new JWKSet(KEY.toPublicJWK());
    }

    public static String user(UUID id) {
        return token(KEY, id, "USER", AUDIENCE, 300);
    }

    public static String admin(UUID id) {
        return token(KEY, id, "ADMIN", AUDIENCE, 300);
    }

    public static String expired(UUID id) {
        return token(KEY, id, "USER", AUDIENCE, -60);
    }

    public static String wrongAudience(UUID id) {
        return token(KEY, id, "USER", "other", 300);
    }

    /** Mesmo kid, outra chave: só a assinatura denuncia. */
    public static String foreignKey(UUID id) {
        return token(FOREIGN, id, "ADMIN", AUDIENCE, 300);
    }

    private static String token(RSAKey key, UUID id, String role, String audience, long lifetimeSeconds) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER).audience(audience).subject(id.toString())
                .claim("name", "Pessoa de Teste").claim("roles", List.of(role))
                .claim("sid", UUID.randomUUID().toString()).jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now.minusSeconds(120)))
                .expirationTime(Date.from(now.plusSeconds(lifetimeSeconds)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException exception) {
            throw new IllegalStateException(exception);
        }
        return jwt.serialize();
    }

    private static RSAKey key(String id) {
        try {
            return new RSAKeyGenerator(2048).keyID(id).generate();
        } catch (JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }
}

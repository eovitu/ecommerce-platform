package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TokenHttpTest extends HttpTestBase {

    @Test
    void jwksPublishesOnlyPublicFields() throws Exception {
        var response = send("GET", "/.well-known/jwks.json", null);

        assertEquals(200, response.statusCode());
        var keys = body(response).get("keys");
        assertEquals(1, keys.size());
        assertEquals(Set.of("kty", "n", "e", "kid", "use", "alg"), new TreeSet<>(keys.get(0).propertyNames()));
        RSAKey key = (RSAKey) JWKSet.parse(response.body()).getKeys().get(0);
        assertEquals(key.computeThumbprint().toString(), key.getKeyID());
    }

    @Test
    void accessTokenHasExactlyTheContractClaims() throws Exception {
        Account account = insertUser();
        SignedJWT jwt = SignedJWT.parse(signIn(account).accessToken());
        RSAKey key = (RSAKey) JWKSet.parse(send("GET", "/.well-known/jwks.json", null).body()).getKeys().get(0);

        assertTrue(jwt.verify(new RSASSAVerifier(key)));
        assertEquals(JWSAlgorithm.RS256, jwt.getHeader().getAlgorithm());
        assertEquals(key.getKeyID(), jwt.getHeader().getKeyID());
        var claims = jwt.getJWTClaimsSet();
        assertEquals(Set.of("iss", "aud", "sub", "name", "roles", "sid", "jti", "iat", "exp"),
                claims.getClaims().keySet());
        assertEquals("https://identity.ecommerce.local", claims.getIssuer());
        assertEquals("ecommerce-api", jwt.getPayload().toJSONObject().get("aud"));
        assertEquals(account.id().toString(), claims.getSubject());
        assertEquals("Cliente Teste", claims.getStringClaim("name"));
        assertEquals(List.of("USER"), claims.getStringListClaim("roles"));
        assertEquals(jdbc.queryForObject("SELECT id FROM user_session", UUID.class).toString(),
                claims.getStringClaim("sid"));
        UUID.fromString(claims.getJWTID());
        assertEquals(300_000, claims.getExpirationTime().getTime() - claims.getIssueTime().getTime());
    }
}

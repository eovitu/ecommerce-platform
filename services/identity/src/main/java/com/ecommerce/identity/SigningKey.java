package com.ecommerce.identity;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import org.springframework.stereotype.Component;

@Component
class SigningKey {

    private final RSAKey jwk;

    SigningKey(IdentityProperties properties) {
        Path path = properties.signing().privateKeyPath();
        if (path == null) {
            throw new IllegalStateException("identity.signing.private-key-path is required");
        }
        try {
            String pem = Files.readString(path).replaceAll("-----[A-Z ]+-----|\\s", "");
            KeyFactory factory = KeyFactory.getInstance("RSA");
            var privateKey = (RSAPrivateCrtKey) factory.generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
            var publicKey = (RSAPublicKey) factory.generatePublic(
                    new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            jwk = new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyIDFromThumbprint()
                    .build();
        } catch (IOException | GeneralSecurityException | JOSEException | RuntimeException exception) {
            // A causa fica de fora para que nenhum trecho da chave chegue ao log.
            throw new IllegalStateException("Cannot read a PKCS#8 RSA private key from " + path);
        }
    }

    RSAKey jwk() {
        return jwk;
    }

    RSAKey publicJwk() {
        return jwk.toPublicJWK();
    }
}

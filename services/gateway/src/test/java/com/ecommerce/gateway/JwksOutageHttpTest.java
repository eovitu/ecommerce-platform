package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Classe à parte: um cache curto faria os outros testes esbarrarem no limite de busca de chaves. */
@TestPropertySource(properties = "gateway.jwks-cache-ttl=1s")
class JwksOutageHttpTest extends GatewayHttpTest {

    @Test
    void keysStayUsableWhileIdentityIsDown() throws InterruptedException {
        assertThat(get("/api/v1/orders", bearer(Tokens.user())).statusCode()).isEqualTo(200);
        JWKS.stop();
        try {
            // Com o cache vencido, só a tolerância à queda ainda tem as chaves.
            Thread.sleep(1500);
            assertThat(get("/api/v1/orders", bearer(Tokens.user())).statusCode()).isEqualTo(200);
        } finally {
            JWKS.start();
        }
    }
}

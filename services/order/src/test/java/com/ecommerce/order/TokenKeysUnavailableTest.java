package com.ecommerce.order;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.test.PostgresTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Sem identity e sem chave em cache, o token não foi recusado: ninguém pode ser mandado entrar de novo. */
@SpringBootTest(properties = {"orders.scheduling.enabled=false", "spring.kafka.listener.auto-startup=false",
        "platform.jwt.jwk-set-uri=http://127.0.0.1:1/jwks"})
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class TokenKeysUnavailableTest {

    @Autowired
    MockMvc http;

    @Test
    void answers503InsteadOf401() throws Exception {
        for (int i = 0; i < 4; i++) {
            http.perform(get("/api/v1/orders").header("Authorization",
                            "Bearer " + com.ecommerce.platform.test.TestTokens.user(java.util.UUID.randomUUID())))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }
}

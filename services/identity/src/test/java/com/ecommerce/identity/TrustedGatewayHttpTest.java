package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "identity.trusted-gateway=true")
class TrustedGatewayHttpTest extends HttpTestBase {

    @Test
    void countsByTheAddressSentByTheGateway() throws Exception {
        for (int i = 0; i < 11; i++) {
            assertEquals(401, login("client" + i + "@example.com", "Wrong@123",
                    "X-Client-Ip", "203.0.113." + i).statusCode());
        }
        for (int i = 0; i < 9; i++) {
            assertEquals(401, login("same" + i + "@example.com", "Wrong@123",
                    "X-Client-Ip", "198.51.100.1").statusCode());
        }
        assertEquals(429, login("last@example.com", "Wrong@123", "X-Client-Ip", "198.51.100.1").statusCode());
    }
}

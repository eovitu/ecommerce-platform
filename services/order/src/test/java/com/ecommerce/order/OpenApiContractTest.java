package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.ecommerce.platform.test.OpenApiContract;
import org.junit.jupiter.api.Test;

class OpenApiContractTest extends IntegrationTest {

    @Test
    void matchesTheVersionedContract() throws Exception {
        Result result = send(get("/v3/api-docs"));

        assertEquals(200, result.status());
        OpenApiContract.verify("order", result.body());
    }

    @Test
    void healthProbesArePublic() {
        assertEquals(200, send(get("/actuator/health/liveness")).status());
        assertEquals(200, send(get("/actuator/health/readiness")).status());
    }
}

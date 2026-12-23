package com.ecommerce.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.test.OpenApiContract;
import org.junit.jupiter.api.Test;

class OpenApiContractTest extends ApiTest {

    @Test
    void httpApiMatchesThePinnedContract() throws Exception {
        String actual = http.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        OpenApiContract.verify("catalog", actual);
    }
}

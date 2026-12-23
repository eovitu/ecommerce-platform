package com.ecommerce.identity;

import com.ecommerce.platform.test.OpenApiContract;
import org.junit.jupiter.api.Test;

class OpenApiContractTest extends HttpTestBase {

    @Test
    void httpApiMatchesThePinnedContract() throws Exception {
        OpenApiContract.verify("identity", send("GET", "/v3/api-docs", null).body());
    }
}

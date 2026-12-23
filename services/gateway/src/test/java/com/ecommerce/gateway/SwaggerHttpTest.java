package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "gateway.swagger.enabled=true")
class SwaggerHttpTest extends GatewayHttpTest {

    @Test
    void pageAndAssetsArePublic() {
        var page = get("/swagger-ui.html");

        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).contains("/swagger-ui/init.js", "/swagger-ui/swagger-ui-bundle.js");
        for (String file : List.of("swagger-ui.css", "swagger-ui-bundle.js", "swagger-ui-standalone-preset.js")) {
            assertThat(get("/swagger-ui/" + file).statusCode()).as(file).isEqualTo(200);
        }
        assertThat(get("/swagger-ui/init.js").body()).contains("/v3/api-docs/identity", "/v3/api-docs/catalog",
                "/v3/api-docs/order", "/v3/api-docs/search");
        assertThat(get("/swagger-ui/index.html").statusCode()).isEqualTo(404);
    }

    @Test
    void eachContractComesFromItsServiceWithTheGatewayAsServer() {
        ORDER.behaviour = hit -> new StubService.Reply(200,
                "{\"openapi\":\"3.1.0\",\"servers\":[{\"url\":\"http://order:8080\"}],\"paths\":{}}", List.of(), 0);

        var response = get("/v3/api-docs/order");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"servers\":[{\"url\":\"/\"}]").doesNotContain("order:8080");
        assertThat(ORDER.hits).extracting(StubService.Hit::path).containsExactly("/v3/api-docs");
        assertThat(get("/v3/api-docs/gateway").statusCode()).isEqualTo(404);
    }

    @Test
    void aServiceThatIsOutOnlyLosesItsOwnContract() {
        SEARCH.stop();

        assertThat(get("/v3/api-docs/search").statusCode()).isEqualTo(503);
        assertThat(get("/swagger-ui.html").statusCode()).isEqualTo(200);
    }
}

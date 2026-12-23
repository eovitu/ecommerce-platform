package com.ecommerce.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class SecurityApiTest extends ApiTest {

    private static List<MockHttpServletRequestBuilder> adminRoutes() {
        String id = UUID.randomUUID().toString();
        return List.of(
                get(ADMIN_PRODUCTS),
                get(ADMIN_PRODUCTS + "/" + id),
                post(ADMIN_PRODUCTS),
                put(ADMIN_PRODUCTS + "/" + id),
                post(ADMIN_PRODUCTS + "/" + id + "/archive"),
                post(ADMIN_PRODUCTS + "/" + id + "/images"),
                post(ADMIN_CATEGORIES),
                put(ADMIN_CATEGORIES + "/" + id),
                delete(ADMIN_CATEGORIES + "/" + id));
    }

    @Test
    void anonymousCannotReachAdminRoutes() throws Exception {
        for (var request : adminRoutes()) {
            http.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
    }

    @Test
    void ordinaryUserIsForbiddenOnAdminRoutes() throws Exception {
        for (var request : adminRoutes()) {
            http.perform(asUser(request)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    @Test
    void healthAndDocsArePublic() throws Exception {
        for (String url : List.of("/actuator/health/liveness", "/actuator/health/readiness", "/v3/api-docs",
                "/api/v1/categories", PRODUCTS)) {
            http.perform(get(url)).andExpect(status().isOk());
        }
    }
}

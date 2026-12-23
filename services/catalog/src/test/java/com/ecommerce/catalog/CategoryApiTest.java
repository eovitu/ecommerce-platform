package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CategoryApiTest extends ApiTest {

    private static final String CATEGORIES = "/api/v1/categories";

    @Test
    void listsCategoriesByNameWithoutAuthentication() throws Exception {
        category("Mesa");
        category("  Cabos ");
        http.perform(get(CATEGORIES))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("Cabos"))
                .andExpect(jsonPath("$.items[1].name").value("Mesa"))
                .andExpect(jsonPath("$.nextCursor").isEmpty());
    }

    @Test
    void nameIsUniqueIgnoringCaseAndSpaces() throws Exception {
        category("Áudio");
        String desk = category("Mesa");
        http.perform(asAdmin(body(post(ADMIN_CATEGORIES), Map.of("name", "  áUDIO "))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_ALREADY_EXISTS"));
        http.perform(asAdmin(body(put(ADMIN_CATEGORIES + "/" + desk), Map.of("name", "ÁUDIO"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_ALREADY_EXISTS"));
        http.perform(asAdmin(body(put(ADMIN_CATEGORIES + "/" + desk), Map.of("name", "MESA"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("MESA"));
    }

    @Test
    void concurrentCreationOfTheSameNameGivesOneConflict() throws Exception {
        List<Integer> statuses = race("LOCK TABLE category IN EXCLUSIVE MODE",
                () -> http.perform(asAdmin(body(post(ADMIN_CATEGORIES), Map.of("name", "Mesa"))))
                        .andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactly(201, 409);
    }

    @Test
    void validatesNameAndIdentifiers() throws Exception {
        for (String name : List.of(" a ", "", "a".repeat(81))) {
            http.perform(asAdmin(body(post(ADMIN_CATEGORIES), Map.of("name", name))))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.errors[0].field").value("name"));
        }
        http.perform(asAdmin(body(post(ADMIN_CATEGORIES), "{}"))).andExpect(status().isUnprocessableContent());
        String unknown = ADMIN_CATEGORIES + "/" + UUID.randomUUID();
        http.perform(asAdmin(body(put(unknown), Map.of("name", "Mesa"))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
        http.perform(asAdmin(delete(unknown))).andExpect(status().isNotFound());
        http.perform(asAdmin(delete(ADMIN_CATEGORIES + "/x"))).andExpect(status().isBadRequest());
    }

    @Test
    void categoryInUseCannotBeDeleted() throws Exception {
        String used = category("Mesa");
        String free = category("Cabos");
        String product = product("Produto", used);
        archive(product);
        http.perform(asAdmin(delete(ADMIN_CATEGORIES + "/" + used)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CATEGORY_IN_USE"));
        http.perform(asAdmin(delete(ADMIN_CATEGORIES + "/" + free))).andExpect(status().isNoContent());
        assertThat(fetch(CATEGORIES).get("items").size()).isEqualTo(1);
    }
}

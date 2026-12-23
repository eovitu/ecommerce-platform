package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class ProductQueryApiTest extends ApiTest {

    @Test
    void byIdsReturnsOnlyActiveOnesInTheRequestedOrder() throws Exception {
        String category = category("Mesa");
        String first = product("Primeiro", category);
        String archived = product("Arquivado", category);
        String last = product("Último", category);
        archive(archived);

        String query = String.join(",", last, UUID.randomUUID().toString(), archived, first, last);
        JsonNode page = read(http.perform(get(PRODUCTS).param("ids", query)).andExpect(status().isOk()));

        assertThat(ids(page)).containsExactly(last, first);
        assertThat(page.get("nextCursor").isNull()).isTrue();
        assertThat(page.get("items").get(0).get("price").asString()).isEqualTo("10.50");
    }

    @Test
    void byIdsAcceptsFiftyAndRefusesNoneOrMore() throws Exception {
        http.perform(get(PRODUCTS).param("ids", randomIds(50))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        for (String invalid : List.of("", randomIds(51))) {
            http.perform(get(PRODUCTS).param("ids", invalid)).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").value("ids"));
        }
        http.perform(get(PRODUCTS).param("ids", "abc")).andExpect(status().isBadRequest());
    }

    @Test
    void byIdsDoesNotCombineWithCategoryOrCursor() throws Exception {
        for (String other : List.of("category", "cursor")) {
            http.perform(get(PRODUCTS).param("ids", randomIds(1)).param(other, UUID.randomUUID().toString()))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.errors[0].field").value("ids"));
        }
    }

    @Test
    void adminFiltersByNameIgnoringCaseAndByCategory() throws Exception {
        String desk = category("Mesa");
        String audio = category("Áudio");
        String mouse = product("Mouse Pad", desk);
        String wireless = product("MOUSE sem fio", audio);
        product("Luminária", desk);

        assertThat(ids(fetch(ADMIN_PRODUCTS + "?q=mouse"))).containsExactly(wireless, mouse);
        assertThat(ids(fetch(ADMIN_PRODUCTS + "?category=" + desk + "&q=mouse"))).containsExactly(mouse);
        assertThat(ids(fetch(ADMIN_PRODUCTS + "?category=" + audio))).containsExactly(wireless);
        assertThat(ids(fetch(ADMIN_PRODUCTS + "?q="))).hasSize(3);
        archive(mouse);
        assertThat(ids(fetch(ADMIN_PRODUCTS + "?q=mouse&status=ARCHIVED"))).containsExactly(mouse);
    }

    @Test
    void percentAndUnderscoreAreOrdinaryText() throws Exception {
        String category = category("Mesa");
        String percent = product("Cabo 100% cobre", category);
        String underscore = product("Cabo usb_c", category);
        product("Cabo usbXc 100 cobre", category);

        http.perform(asAdmin(get(ADMIN_PRODUCTS).param("q", "%"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(percent));
        http.perform(asAdmin(get(ADMIN_PRODUCTS).param("q", "usb_c"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(underscore));
        http.perform(asAdmin(get(ADMIN_PRODUCTS).param("q", "a\0b"))).andExpect(status().isUnprocessableContent());
    }

    private static String randomIds(int count) {
        return Stream.generate(() -> UUID.randomUUID().toString()).limit(count).collect(Collectors.joining(","));
    }
}

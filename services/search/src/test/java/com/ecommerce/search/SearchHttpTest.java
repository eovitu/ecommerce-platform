package com.ecommerce.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.test.OpenApiContract;
import com.ecommerce.platform.test.TestTokens;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

class SearchHttpTest extends SearchTest {

    @Test
    void filtersSortsAndCounts() {
        UUID cheap = product("Caneta azul", "Ponta fina", "3.50", DESK);
        UUID sound = product("Caneta gravadora", "Grava aulas", "250.00", SOUND, DESK);
        product("Caneta de luxo", "Com estojo", "9999999999.99", DESK);
        products.saveAvailability(cheap, 1, true);
        products.addSold(sound, 7);
        drain();

        JsonNode all = fetch("/api/v1/search?q=canetas&sort=price_asc");
        assertThat(names(all)).containsExactly("Caneta azul", "Caneta gravadora", "Caneta de luxo");
        assertThat(all.at("/facets/categories").toString()).isEqualTo("""
                [{"id":"%s","name":"Escritório","count":3},{"id":"%s","name":"Áudio | Vídeo","count":1}]"""
                .formatted(DESK, SOUND));
        assertThat(all.at("/facets/inStock").intValue()).isOne();
        assertThat(all.at("/facets/price").toString()).isEqualTo("{\"min\":\"3.50\",\"max\":\"9999999999.99\"}");

        JsonNode onlySound = fetch("/api/v1/search?category=" + SOUND);
        assertThat(names(onlySound)).containsExactly("Caneta gravadora");
        assertThat(onlySound.get("total").intValue()).isOne();
        assertThat(onlySound.at("/facets/categories")).hasSize(2);
        assertThat(onlySound.at("/facets/price/max").asString()).isEqualTo("250.00");

        assertThat(names(fetch("/api/v1/search?inStock=true"))).containsExactly("Caneta azul");
        assertThat(names(fetch("/api/v1/search?minPrice=3.51&maxPrice=250.00"))).containsExactly("Caneta gravadora");
        assertThat(names(fetch("/api/v1/search?sort=price_desc")).getFirst()).isEqualTo("Caneta de luxo");
        assertThat(names(fetch("/api/v1/search?sort=best_selling")).getFirst()).isEqualTo("Caneta gravadora");
        assertThat(names(fetch("/api/v1/search?sort=newest")).getFirst()).isEqualTo("Caneta de luxo");
        assertThat(names(fetch("/api/v1/search?q=  "))).hasSize(3);
    }

    @Test
    void anEmptyResultHasNoPriceRange() {
        JsonNode none = fetch("/api/v1/search?q=nada");
        assertThat(none.get("total").intValue()).isZero();
        assertThat(none.at("/facets/price").isMissingNode()).isTrue();
    }

    @Test
    void aFilterThatHidesEverythingDoesNotTurnIntoAnotherWord() {
        product("Porta de madeira", "Lisa", "300.00");
        products.saveAvailability(product("Vinho do Porto", "Garrafa", "120.00"), 1, true);
        drain();
        assertThat(names(fetch("/api/v1/search?q=porta&inStock=true"))).isEmpty();
        assertThat(names(fetch("/api/v1/search?q=portp&inStock=true"))).containsExactly("Vinho do Porto");
    }

    @Test
    void aCategoryBeingRenamedAppearsOnce() {
        product("Lápis", "HB", "2.00", DESK);
        products.saveProduct(UUID.randomUUID(), 0, json.readTree(data("Borracha", "Branca", "1.00", "ACTIVE", DESK)
                .toString().replace("Escritório", "Papelaria")));
        drain();
        JsonNode categories = fetch("/api/v1/search").at("/facets/categories");
        assertThat(categories).hasSize(1);
        assertThat(categories.at("/0/count").intValue()).isEqualTo(2);
    }

    @Test
    void pagesDoNotRepeatNorSkipEvenWhenEverythingTies() {
        for (int i = 0; i < 25; i++) {
            product("Régua igual", "Trinta centímetros", "5.00", DESK);
        }
        drain();
        Set<String> seen = new HashSet<>();
        for (int page = 1; page <= 4; page++) {
            fetch("/api/v1/search?q=regua&size=7&page=" + page).get("items")
                    .forEach(item -> assertThat(seen.add(item.get("id").asString())).isTrue());
        }
        assertThat(seen).hasSize(25);
    }

    @ParameterizedTest
    @ValueSource(strings = {"?page=0", "?page=101&size=100", "?page=2147483647&size=100", "?size=0", "?size=101",
        "?sort=id", "?minPrice=-1", "?maxPrice=1.999", "?minPrice=99999999999", "/suggest?q=a"})
    void refusesWhatIsOutOfRange(String query) throws Exception {
        http.perform(get("/api/v1/search" + query)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {"?category=x", "?minPrice=abc", "?page=x", "?inStock=talvez", "/suggest"})
    void refusesWhatCannotBeRead(String query) throws Exception {
        http.perform(get("/api/v1/search" + query)).andExpect(status().isBadRequest());
    }

    @Test
    void refusesALongQuery() throws Exception {
        http.perform(get("/api/v1/search").param("q", "a".repeat(100))).andExpect(status().isOk());
        http.perform(get("/api/v1/search").param("q", "a".repeat(101))).andExpect(status().isUnprocessableContent());
    }

    @Test
    void onlyAnAdministratorReindexesAndOneAtATime() throws Exception {
        String path = "/api/v1/admin/search/reindex";
        http.perform(post(path)).andExpect(status().isUnauthorized());
        http.perform(get(path)).andExpect(status().isUnauthorized());
        http.perform(post(path).header("Authorization", "Bearer " + TestTokens.user(UUID.randomUUID())))
                .andExpect(status().isForbidden());
        http.perform(post("/api/v1/search")).andExpect(status().isUnauthorized());

        String admin = "Bearer " + TestTokens.admin(UUID.randomUUID());
        http.perform(post(path).header("Authorization", admin)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("RUNNING"));
        http.perform(post(path).header("Authorization", admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REINDEX_RUNNING"));
        drain();
        http.perform(get(path).header("Authorization", admin)).andExpect(jsonPath("$.status").value("DONE"));
        db.sql("TRUNCATE reindex").update();
        http.perform(get(path).header("Authorization", admin)).andExpect(status().isNotFound());
    }

    @Test
    void httpApiMatchesThePinnedContract() throws Exception {
        OpenApiContract.verify("search", http.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}

package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

class ProductApiTest extends ApiTest {

    @Test
    void createsAndReturnsTheFullProductBody() throws Exception {
        String desk = category("Mesa");
        String audio = category("Áudio");
        Map<String, Object> body = productBody("  Headset  ", audio, desk, desk);
        body.put("price", "279.9");
        body.put("images", List.of(Map.of("url", "https://cdn.test/a.jpg", "alt", "Frente"),
                Map.of("url", "/media/b.webp", "alt", "Lado")));

        JsonNode created = create(body);

        assertThat(created.propertyNames()).containsExactlyInAnyOrder("id", "name", "description", "price", "status",
                "version", "categories", "images", "createdAt", "updatedAt", "available", "rating");
        assertThat(created.get("rating").isNull()).isTrue();
        assertThat(created.get("available").asBoolean()).isFalse();
        assertThat(created.get("name").asString()).isEqualTo("Headset");
        assertThat(created.get("price").isString()).isTrue();
        assertThat(created.get("price").asString()).isEqualTo("279.90");
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(created.get("version").asInt()).isZero();
        assertThat(created.get("categories").size()).isEqualTo(2);
        assertThat(created.get("images").get(0).get("url").asString()).isEqualTo("https://cdn.test/a.jpg");
        assertThat(created.get("images").get(1).get("alt").asString()).isEqualTo("Lado");
        String id = created.get("id").asString();
        assertThat(read(http.perform(get(PRODUCTS + "/" + id)).andExpect(status().isOk()))).isEqualTo(created);
        assertThat(fetch(ADMIN_PRODUCTS + "/" + id)).isEqualTo(created);
    }

    @Test
    void acceptsPriceAsNumberAndImagesAbsent() throws Exception {
        Map<String, Object> body = productBody("Cabo", category("Cabos"));
        body.put("price", 19.9);
        body.remove("images");
        JsonNode created = create(body);
        assertThat(created.get("price").asString()).isEqualTo("19.90");
        assertThat(created.get("images").size()).isZero();
        body.put("price", "9999999999.99");
        assertThat(create(body).get("price").asString()).isEqualTo("9999999999.99");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"10.999\"", "10.999", "0.001", "\"0\"", "-1", "\"10000000000.00\"", "1e30", "null"})
    void rejectsInvalidPriceWithoutRounding(String price) throws Exception {
        String payload = json.writeValueAsString(productBody("Cabo", category("Cabos")))
                .replace("\"10.50\"", price);
        http.perform(asAdmin(body(post(ADMIN_PRODUCTS), payload)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("price"));
        assertThat(jdbc.sql("SELECT count(*) FROM product").query(Integer.class).single()).isZero();
    }

    @Test
    void validatesEveryWriteField() throws Exception {
        String id = category("Mesa");
        Map<String, Object> image = Map.of("url", "/media/a", "alt", "a");
        for (var invalid : List.of(
                Map.entry("name", (Object) " a "),
                Map.entry("name", (Object) "a".repeat(121)),
                Map.entry("name", (Object) "ab\u0000"),
                Map.entry("description", (Object) "abcd"),
                Map.entry("description", (Object) "a".repeat(501)),
                Map.entry("categoryIds", (Object) List.of()),
                Map.entry("categoryIds", (Object) Collections.nCopies(11, id)),
                Map.entry("images", (Object) Collections.nCopies(9, image)),
                Map.entry("images", (Object) List.of(Map.of("url", "http://a.test/x", "alt", "a"))),
                Map.entry("images", (Object) List.of(Map.of("url", "/other/x", "alt", "a"))),
                Map.entry("images", (Object) List.of(Map.of("url", "/media/a", "alt", " "))),
                Map.entry("images", (Object) List.of(Map.of("alt", "a"))),
                Map.entry("images", (Object) Collections.singletonList(null)))) {
            Map<String, Object> body = productBody("Produto", id);
            body.put(invalid.getKey(), invalid.getValue());
            http.perform(asAdmin(body(post(ADMIN_PRODUCTS), body)))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        http.perform(asAdmin(body(post(ADMIN_PRODUCTS), "{")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void unknownCategoryIsRejectedAndNothingIsWritten() throws Exception {
        String desk = category("Mesa");
        http.perform(asAdmin(body(post(ADMIN_PRODUCTS),
                        productBody("Produto", desk, UUID.randomUUID().toString()))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
        assertThat(jdbc.sql("SELECT count(*) FROM product").query(Integer.class).single()).isZero();

        JsonNode created = create(productBody("Original", desk));
        Map<String, Object> update = productBody("Alterado", UUID.randomUUID().toString());
        update.put("version", 0);
        String url = ADMIN_PRODUCTS + "/" + created.get("id").asString();
        http.perform(asAdmin(body(put(url), update)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));
        assertThat(fetch(url)).isEqualTo(created);
    }

    @Test
    void updateReplacesTheProductAndChecksTheVersion() throws Exception {
        String desk = category("Mesa");
        String audio = category("Áudio");
        Map<String, Object> original = productBody("Original", desk);
        original.put("images", List.of(Map.of("url", "/media/a", "alt", "a")));
        String url = ADMIN_PRODUCTS + "/" + create(original).get("id").asString();

        Map<String, Object> update = productBody("Novo nome", audio);
        update.put("price", "99.00");
        update.put("version", 0);
        http.perform(asAdmin(body(put(url), update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Novo nome"))
                .andExpect(jsonPath("$.price").value("99.00"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.categories.length()").value(1))
                .andExpect(jsonPath("$.categories[0].id").value(audio))
                .andExpect(jsonPath("$.images.length()").value(0));

        http.perform(asAdmin(body(put(url), update)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        update.put("version", 1.9);
        http.perform(asAdmin(body(put(url), update))).andExpect(status().isBadRequest());
        update.remove("version");
        http.perform(asAdmin(body(put(url), update)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.errors[0].field").value("version"));
        update.put("version", 0);
        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + UUID.randomUUID()), update)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    @Test
    void twoConcurrentUpdatesOneWinsAndTheOtherConflicts() throws Exception {
        String desk = category("Mesa");
        String id = product("Original", desk);
        Map<String, Object> update = productBody("Disputado", desk);
        update.put("version", 0);

        List<Integer> statuses = race("SELECT 1 FROM product FOR UPDATE",
                () -> http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + id), update)))
                        .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactly(200, 409);
        assertThat(fetch(ADMIN_PRODUCTS + "/" + id).get("version").asInt()).isEqualTo(1);
    }

    @Test
    void archiveIsIdempotentAndHidesFromThePublic() throws Exception {
        String desk = category("Mesa");
        String kept = product("Fica", desk);
        String gone = product("Sai", desk);

        for (int attempt = 0; attempt < 2; attempt++) {
            http.perform(asAdmin(post(ADMIN_PRODUCTS + "/" + gone + "/archive")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ARCHIVED"))
                    .andExpect(jsonPath("$.version").value(1));
        }

        assertThat(ids(fetch(PRODUCTS))).containsExactly(kept);
        http.perform(get(PRODUCTS + "/" + gone))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        http.perform(get(PRODUCTS + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
        assertThat(fetch(ADMIN_PRODUCTS + "/" + gone).get("status").asString()).isEqualTo("ARCHIVED");
        assertThat(ids(fetch(ADMIN_PRODUCTS))).containsExactlyInAnyOrder(kept, gone);
        assertThat(ids(fetch(ADMIN_PRODUCTS + "?status=ARCHIVED"))).containsExactly(gone);
        assertThat(ids(fetch(ADMIN_PRODUCTS + "?status=ACTIVE"))).containsExactly(kept);
        http.perform(asAdmin(post(ADMIN_PRODUCTS + "/" + UUID.randomUUID() + "/archive")))
                .andExpect(status().isNotFound());
    }

    @Test
    void publicListFiltersByCategory() throws Exception {
        String desk = category("Mesa");
        String audio = category("Áudio");
        String both = product("Os dois", desk, audio);
        String onlyDesk = product("Só mesa", desk);

        assertThat(ids(fetch(PRODUCTS))).containsExactly(onlyDesk, both);
        assertThat(ids(fetch(PRODUCTS + "?category=" + audio))).containsExactly(both);
        assertThat(ids(fetch(PRODUCTS + "?category=" + UUID.randomUUID()))).isEmpty();
    }

    @Test
    void paginationIsStableWhenRowsShareTheSameTimestamp() throws Exception {
        String desk = category("Mesa");
        List<String> created = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            created.add(product("Produto " + i, desk));
        }
        // Três empatados e os demais separados por 1 microssegundo.
        jdbc.sql("UPDATE product SET created_at = TIMESTAMPTZ '2026-01-01 10:00:00.000001Z'").update();
        for (int i = 0; i < 4; i++) {
            jdbc.sql("UPDATE product SET created_at = created_at + make_interval(secs => :micros * 0.000001) "
                            + "WHERE id = :id")
                    .param("micros", i + 1).param("id", UUID.fromString(created.get(i))).update();
        }
        List<String> expected = jdbc.sql("SELECT id FROM product ORDER BY created_at DESC, id DESC")
                .query((row, n) -> row.getString("id")).list();

        for (String base : List.of(PRODUCTS, ADMIN_PRODUCTS)) {
            for (int limit : List.of(1, 2, 3)) {
                List<String> seen = new ArrayList<>();
                String cursor = null;
                do {
                    JsonNode page = fetch(base + "?limit=" + limit + (cursor == null ? "" : "&cursor=" + cursor));
                    seen.addAll(ids(page));
                    cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asString();
                } while (cursor != null && seen.size() <= 7);
                assertThat(seen).isEqualTo(expected);
            }
        }
    }

    @Test
    void pageSizeDefaultsToTwenty() throws Exception {
        String desk = category("Mesa");
        for (int i = 0; i < 21; i++) {
            product("Produto " + i, desk);
        }
        JsonNode page = fetch(PRODUCTS);
        assertThat(page.get("items").size()).isEqualTo(20);
        assertThat(page.get("nextCursor").isString()).isTrue();
        assertThat(fetch(PRODUCTS + "?limit=100").get("nextCursor").isNull()).isTrue();
    }

    @Test
    void rejectsBadPaginationAndIdentifiers() throws Exception {
        for (String base : List.of(PRODUCTS, ADMIN_PRODUCTS)) {
            for (String cursor : List.of("abc", "", "%%%", "MjAyNnx4")) {
                http.perform(asAdmin(get(base).queryParam("cursor", cursor)))
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
            }
            for (String limit : List.of("0", "101")) {
                http.perform(asAdmin(get(base).queryParam("limit", limit)))
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.code").value("INVALID_LIMIT"));
            }
            http.perform(asAdmin(get(base).queryParam("limit", "1.5"))).andExpect(status().isBadRequest());
            http.perform(asAdmin(get(base + "/not-a-uuid"))).andExpect(status().isBadRequest());
        }
        http.perform(get(PRODUCTS).queryParam("category", "x")).andExpect(status().isBadRequest());
        http.perform(asAdmin(get(ADMIN_PRODUCTS).queryParam("status", "x"))).andExpect(status().isBadRequest());
    }

    @Test
    void aPageTakesAtMostFourStatements() throws Exception {
        String desk = category("Mesa");
        String audio = category("Áudio");
        for (int i = 0; i < 10; i++) {
            Map<String, Object> body = productBody("Produto " + i, desk, audio);
            body.put("images", IntStream.range(0, 3)
                    .mapToObj(n -> Map.of("url", "/media/" + n, "alt", "a")).toList());
            create(body);
        }
        for (String url : List.of(PRODUCTS, PRODUCTS + "?category=" + desk, ADMIN_PRODUCTS)) {
            SqlCounter.STATEMENTS.set(0);
            assertThat(fetch(url).get("items").size()).isEqualTo(10);
            assertThat(SqlCounter.STATEMENTS.get()).isBetween(1, 4);
        }
    }
}

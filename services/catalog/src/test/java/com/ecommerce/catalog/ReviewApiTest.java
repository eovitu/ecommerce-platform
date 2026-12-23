package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class ReviewApiTest extends ApiTest {

    private static final Instant BASE = Instant.parse("2026-01-10T12:00:00.123456Z");

    @Test
    void summarisesTheRatingsAndAlwaysListsTheFiveRows() throws Exception {
        String id = product("Fone", category("Áudio"));
        for (int rating : new int[] {5, 5, 4, 1}) {
            review(id, rating, BASE, false);
        }

        JsonNode page = publicRead(reviews(id));

        // 15 / 4 = 3,75, que sobe para 3,8.
        assertThat(page.get("average").asDouble()).isEqualTo(3.8);
        assertThat(page.get("count").asInt()).isEqualTo(4);
        List<String> rows = new ArrayList<>();
        page.get("distribution").forEach(row -> rows.add(row.get("rating").asInt() + ":" + row.get("count").asInt()));
        assertThat(rows).containsExactly("5:2", "4:1", "3:0", "2:0", "1:1");
        JsonNode item = page.get("items").get(0);
        assertThat(item.propertyNames()).containsExactlyInAnyOrder("id", "rating", "author", "title", "body",
                "createdAt");
        assertThat(item.get("createdAt").asString()).isEqualTo(BASE.toString());
        assertThat(page.get("nextCursor").isNull()).isTrue();
    }

    @Test
    void aProductWithoutReviewsHasNoAverage() throws Exception {
        String id = product("Fone", category("Áudio"));

        JsonNode page = publicRead(reviews(id));

        assertThat(page.get("average").isNull()).isTrue();
        assertThat(page.get("count").asInt()).isZero();
        assertThat(page.get("distribution").size()).isEqualTo(5);
        assertThat(page.get("items").size()).isZero();
        assertThat(publicRead(PRODUCTS + "/" + id).get("rating").isNull()).isTrue();
    }

    @Test
    void pagesFromTheNewestWithoutRepeatingOrSkipping() throws Exception {
        String id = product("Fone", category("Áudio"));
        List<String> expected = new ArrayList<>();
        // Três no mesmo instante: quem desempata é o id.
        List<String> tied = new ArrayList<>(List.of(review(id, 5, BASE, false), review(id, 4, BASE, false),
                review(id, 3, BASE, false)));
        String newest = review(id, 2, BASE.plusSeconds(60), false);
        String oldest = review(id, 1, BASE.minusSeconds(60), false);
        tied.sort((a, b) -> b.compareTo(a));
        expected.add(newest);
        expected.addAll(tied);
        expected.add(oldest);

        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = publicRead(reviews(id) + "?limit=2" + (cursor == null ? "" : "&cursor=" + cursor));
            seen.addAll(ids(page));
            assertThat(page.get("count").asInt()).isEqualTo(5);
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asString();
            pages++;
        } while (cursor != null && pages < 10);

        assertThat(seen).containsExactlyElementsOf(expected);
        assertThat(pages).isEqualTo(3);
    }

    @Test
    void aMissingOrArchivedProductIsNotFound() throws Exception {
        String archived = product("Arquivado", category("Mesa"));
        review(archived, 5, BASE, false);
        archive(archived);

        for (String id : List.of(archived, UUID.randomUUID().toString())) {
            http.perform(get(reviews(id))).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
        }
    }

    @Test
    void refusesTheSameLimitsAndCursorsAsTheProductList() throws Exception {
        String url = reviews(product("Fone", category("Áudio")));

        http.perform(get(url).param("limit", "100")).andExpect(status().isOk());
        for (String limit : List.of("0", "101")) {
            http.perform(get(url).param("limit", limit)).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVALID_LIMIT"));
        }
        http.perform(get(url).param("cursor", "lixo")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
        http.perform(get(url).param("limit", "abc")).andExpect(status().isBadRequest());
    }

    @Test
    void featuredShowsOnlyMarkedReviewsOfActiveProductsNewestFirst() throws Exception {
        String category = category("Áudio");
        Map<String, Object> body = productBody("Com foto", category);
        body.put("images", List.of(Map.of("url", "/media/a.jpg", "alt", "Primeira"),
                Map.of("url", "/media/b.jpg", "alt", "Segunda")));
        String pictured = create(body).get("id").asString();
        String bare = product("Sem foto", category);
        String archived = product("Arquivado", category);
        String older = review(pictured, 5, BASE, true);
        String newer = review(bare, 4, BASE.plusSeconds(60), true);
        review(pictured, 3, BASE.plusSeconds(120), false);
        review(archived, 5, BASE.plusSeconds(180), true);
        archive(archived);

        JsonNode featured = publicRead("/api/v1/reviews/featured");

        assertThat(ids(featured)).containsExactly(newer, older);
        JsonNode first = featured.get("items").get(0);
        assertThat(first.propertyNames()).containsExactlyInAnyOrder("id", "rating", "author", "title", "body",
                "createdAt", "product");
        assertThat(first.at("/product/id").asString()).isEqualTo(bare);
        assertThat(first.at("/product/name").asString()).isEqualTo("Sem foto");
        assertThat(first.at("/product/image").isNull()).isTrue();
        assertThat(featured.at("/items/1/product/image/url").asString()).isEqualTo("/media/a.jpg");
        assertThat(featured.at("/items/1/product/image/alt").asString()).isEqualTo("Primeira");
    }

    @Test
    void featuredDefaultsToSixAndStopsAtTwelve() throws Exception {
        String id = product("Fone", category("Áudio"));
        for (int i = 0; i < 13; i++) {
            review(id, 5, BASE.plusSeconds(i), true);
        }

        assertThat(publicRead("/api/v1/reviews/featured").get("items").size()).isEqualTo(6);
        assertThat(publicRead("/api/v1/reviews/featured?limit=12").get("items").size()).isEqualTo(12);
        for (String limit : List.of("0", "13")) {
            http.perform(get("/api/v1/reviews/featured").param("limit", limit))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("INVALID_LIMIT"));
        }
    }

    @Test
    void theRatingAppearsOnThePageTheListAndTheAdmin() throws Exception {
        String id = product("Fone", category("Áudio"));
        review(id, 5, BASE, false);
        review(id, 4, BASE, false);

        for (JsonNode product : List.of(publicRead(PRODUCTS + "/" + id), publicRead(PRODUCTS).get("items").get(0),
                publicRead(PRODUCTS + "?ids=" + id).get("items").get(0), fetch(ADMIN_PRODUCTS + "/" + id),
                fetch(ADMIN_PRODUCTS).get("items").get(0))) {
            assertThat(product.at("/rating/average").asDouble()).isEqualTo(4.5);
            assertThat(product.at("/rating/count").asInt()).isEqualTo(2);
        }
    }

    @Test
    void theNumberOfQueriesDoesNotGrowWithProductsOrReviews() throws Exception {
        String category = category("Áudio");
        String first = product("Primeiro", category);
        review(first, 5, BASE, true);
        List<String> urls = List.of(ADMIN_PRODUCTS, reviews(first), "/api/v1/reviews/featured");
        List<Integer> before = new ArrayList<>();
        for (String url : urls) {
            before.add(queries(url));
        }

        for (int i = 0; i < 4; i++) {
            String other = product("Outro " + i, category);
            review(other, 4, BASE.plusSeconds(i), true);
            review(first, 3, BASE.plusSeconds(i), true);
        }

        for (int i = 0; i < urls.size(); i++) {
            assertThat(queries(urls.get(i))).as(urls.get(i)).isEqualTo(before.get(i)).isPositive();
        }
    }

    private int queries(String url) throws Exception {
        SqlCounter.STATEMENTS.set(0);
        fetch(url);
        return SqlCounter.STATEMENTS.get();
    }

    private JsonNode publicRead(String url) throws Exception {
        return read(http.perform(get(url)).andExpect(status().isOk()));
    }

    private static String reviews(String productId) {
        return PRODUCTS + "/" + productId + "/reviews";
    }

    private String review(String productId, int rating, Instant createdAt, boolean featured) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO review (id, product_id, rating, author, title, body, featured, created_at) "
                        + "VALUES (:id, :product, :rating, 'Ana', 'Título', 'Texto', :featured, :at)")
                .param("id", id).param("product", UUID.fromString(productId)).param("rating", rating)
                .param("featured", featured).param("at", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC))
                .update();
        return id.toString();
    }
}

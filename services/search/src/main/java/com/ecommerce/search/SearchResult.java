package com.ecommerce.search;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

record SearchResult(List<Item> items, int page, int size, long total, Facets facets) {

    record Item(UUID id, String name, String description,
            @Schema(example = "349.90") String price,
            List<Category> categories,
            @Schema(description = "Ausente quando o produto não tem imagem.")
            @JsonInclude(JsonInclude.Include.NON_NULL) Image image,
            boolean available, Highlights highlights) {
    }

    record Category(UUID id, String name) {
    }

    record Image(String url, String alt) {
    }

    @Schema(description = "Pares [início, fim) no texto, em unidades de string do JavaScript.")
    record Highlights(List<List<Integer>> name, List<List<Integer>> description) {
    }

    record Facets(
            @Schema(description = "Ignora o filtro de categoria e respeita os outros.") List<CategoryCount> categories,
            long inStock,
            @Schema(description = "Ausente quando não há resultado.")
            @JsonInclude(JsonInclude.Include.NON_NULL) PriceRange price) {
    }

    record CategoryCount(UUID id, String name, long count) {
    }

    record PriceRange(@Schema(example = "10.00") String min, @Schema(example = "349.90") String max) {
    }
}

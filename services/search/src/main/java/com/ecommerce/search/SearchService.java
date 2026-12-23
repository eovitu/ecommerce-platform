package com.ecommerce.search;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
class SearchService {

    record Filters(String text, UUID category, BigDecimal minPrice, BigDecimal maxPrice, boolean inStock) {
    }

    record Suggestion(UUID id, String name) {
    }

    private static final String SEARCH = "/" + ProductIndex.ALIAS + "/_search";

    private final Elastic elastic;

    SearchService(Elastic elastic) {
        this.elastic = elastic;
    }

    /** A tolerância a erro só entra quando nada bate: senão "porta" traria também o vinho do Porto. */
    SearchResult search(Filters filters, Sort sort, int page, int size) {
        SearchResult result = search(filters, sort, page, size, false);
        boolean typo = filters.text() != null && result.total() == 0 && result.facets().categories().isEmpty()
                && !existsWithoutFilters(filters);
        return typo ? search(filters, sort, page, size, true) : result;
    }

    /** Com o filtro escondendo tudo, a palavra está certa e o resultado vazio também. */
    private boolean existsWithoutFilters(Filters filters) {
        return !restrictions(filters).isEmpty() && elastic.call("POST", "/" + ProductIndex.ALIAS + "/_count",
                Map.of("query", matching(filters.text(), false))).get("count").longValue() > 0;
    }

    private SearchResult search(Filters filters, Sort sort, int page, int size, boolean tolerant) {
        Object inCategory = filters.category() == null
                ? Map.of("match_all", Map.of()) : Map.of("term", Map.of("categoryIds", filters.category().toString()));
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("timeout", "2s");
        request.put("from", (page - 1) * size);
        request.put("size", size);
        request.put("track_total_hits", true);
        request.put("query", Map.of("bool", Map.of("must", matching(filters.text(), tolerant), "filter", restrictions(filters))));
        // Fora da consulta, para as contagens continuarem mostrando as outras categorias.
        request.put("post_filter", inCategory);
        request.put("sort", sort.clause(filters.text() != null));
        request.put("aggs", Map.of(
                "categories", Map.of("terms", Map.of("field", "categoryKeys", "size", 200)),
                "chosen", Map.of("filter", inCategory, "aggs", Map.of(
                        "inStock", Map.of("filter", Map.of("term", Map.of("available", true))),
                        "min", Map.of("min", Map.of("field", "priceCents")),
                        "max", Map.of("max", Map.of("field", "priceCents"))))));
        request.put("highlight", Map.of(
                "pre_tags", List.of(String.valueOf(ProductIndex.MARK)),
                "post_tags", List.of(String.valueOf(ProductIndex.UNMARK)),
                "number_of_fragments", 0, "require_field_match", false,
                "fields", Map.of("name", Map.of(), "description", Map.of())));

        JsonNode answer = ask(request);
        List<SearchResult.Item> items = new ArrayList<>();
        answer.at("/hits/hits").forEach(hit -> items.add(item(hit)));
        JsonNode chosen = answer.at("/aggregations/chosen");
        // Enquanto uma categoria muda de nome, os dois nomes estão no índice.
        Map<String, SearchResult.CategoryCount> categories = new LinkedHashMap<>();
        answer.at("/aggregations/categories/buckets").forEach(bucket -> {
            String[] key = bucket.get("key").asString().split("\\|", 2);
            categories.merge(key[0], new SearchResult.CategoryCount(UUID.fromString(key[0]), key[1],
                    bucket.get("doc_count").longValue()), (one, other) ->
                    new SearchResult.CategoryCount(one.id(), one.name(), one.count() + other.count()));
        });
        SearchResult.PriceRange price = chosen.at("/min/value").isNumber() ? new SearchResult.PriceRange(
                money(chosen.at("/min/value").longValue()), money(chosen.at("/max/value").longValue())) : null;
        return new SearchResult(items, page, size, answer.at("/hits/total/value").longValue(),
                new SearchResult.Facets(List.copyOf(categories.values()), chosen.at("/inStock/doc_count").longValue(), price));
    }

    /** Como na busca, a tolerância só entra quando nada bate. Com uma ou duas letras, qualquer troca vale demais. */
    List<Suggestion> suggest(String text) {
        List<Suggestion> suggestions = suggest(typing(text));
        return suggestions.isEmpty() && text.strip().length() > 2 ? suggest(misspelled(text)) : suggestions;
    }

    private List<Suggestion> suggest(Object query) {
        JsonNode answer = ask(Map.of(
                "timeout", "1s", "size", 8, "_source", List.of("name"),
                "query", query,
                "sort", Sort.RELEVANCE.clause(true)));
        List<Suggestion> suggestions = new ArrayList<>();
        answer.at("/hits/hits").forEach(hit -> suggestions.add(new Suggestion(
                UUID.fromString(hit.get("_id").asString()), hit.at("/_source/name").asString())));
        return suggestions;
    }

    private static Object typing(String text) {
        return Map.of("multi_match", Map.of("query", text, "type", "bool_prefix", "operator", "and",
                "fields", List.of("name.prefix", "name.prefix._2gram", "name.prefix._3gram")));
    }

    /**
     * Só o nome, para a descrição não sugerir produto sem relação. São duas consultas porque o bool_prefix
     * não tolera erro na última palavra: a primeira cobre quem já começou a seguinte, a outra a palavra inteira.
     */
    private static Object misspelled(String text) {
        Map<String, Object> typing = new LinkedHashMap<>();
        typing.put("query", text);
        typing.put("type", "bool_prefix");
        typing.put("operator", "and");
        typing.put("fuzziness", "AUTO");
        typing.put("prefix_length", 1);
        typing.put("fields", List.of("name.prefix", "name.prefix._2gram", "name.prefix._3gram"));
        return Map.of("bool", Map.of("minimum_should_match", 1, "should", List.of(
                Map.of("multi_match", typing),
                Map.of("multi_match", Map.of("query", text, "operator", "and", "fuzziness", "AUTO",
                        "prefix_length", 1, "fields", List.of("name", "name.exact"))))));
    }

    /** A palavra escrita igual vale mais que o plural ou outra forma dela. */
    private static Object matching(String text, boolean tolerant) {
        if (text == null) {
            return Map.of("match_all", Map.of());
        }
        if (tolerant) {
            return Map.of("multi_match", Map.of("query", text, "operator", "and", "fuzziness", "AUTO",
                    "prefix_length", 1, "fields", List.of("name^3", "description")));
        }
        return Map.of("bool", Map.of("minimum_should_match", 1, "should", List.of(
                Map.of("match", Map.of("name.exact", Map.of("query", text, "operator", "and", "boost", 4))),
                Map.of("multi_match", Map.of("query", text, "type", "cross_fields", "operator", "and",
                        "fields", List.of("name^3", "categoryNames^2", "description"))))));
    }

    /** Uma resposta cortada pelo tempo traria menos produtos como se fossem todos. */
    private JsonNode ask(Map<String, Object> request) {
        JsonNode answer = elastic.call("POST", SEARCH, request);
        if (answer.path("timed_out").asBoolean()) {
            throw new Elastic.UnavailableException("search timed out", null);
        }
        return answer;
    }

    private static List<Object> restrictions(Filters filters) {
        List<Object> restrictions = new ArrayList<>();
        if (filters.inStock()) {
            restrictions.add(Map.of("term", Map.of("available", true)));
        }
        Map<String, Object> price = new LinkedHashMap<>();
        if (filters.minPrice() != null) {
            price.put("gte", cents(filters.minPrice()));
        }
        if (filters.maxPrice() != null) {
            price.put("lte", cents(filters.maxPrice()));
        }
        if (!price.isEmpty()) {
            restrictions.add(Map.of("range", Map.of("priceCents", price)));
        }
        return restrictions;
    }

    private static SearchResult.Item item(JsonNode hit) {
        JsonNode source = hit.get("_source");
        List<SearchResult.Category> categories = new ArrayList<>();
        source.path("categories").forEach(category -> categories.add(new SearchResult.Category(
                UUID.fromString(category.get("id").asString()), category.get("name").asString())));
        JsonNode image = source.path("image");
        return new SearchResult.Item(UUID.fromString(hit.get("_id").asString()), source.get("name").asString(),
                source.get("description").asString(), money(source.get("priceCents").longValue()), categories,
                image.isObject() ? new SearchResult.Image(image.path("url").asString(),
                        image.path("alt").asString("")) : null,
                source.get("available").booleanValue(),
                new SearchResult.Highlights(ranges(hit.at("/highlight/name/0").asString("")),
                        ranges(hit.at("/highlight/description/0").asString(""))));
    }

    /** Posições em vez de HTML: a loja nunca precisa confiar em marcação vinda do nome de um produto. */
    static List<List<Integer>> ranges(String marked) {
        List<List<Integer>> ranges = new ArrayList<>();
        int position = 0;
        int start = 0;
        for (int i = 0; i < marked.length(); i++) {
            switch (marked.charAt(i)) {
                case ProductIndex.MARK -> start = position;
                case ProductIndex.UNMARK -> ranges.add(List.of(start, position));
                default -> position++;
            }
        }
        return ranges;
    }

    private static long cents(BigDecimal price) {
        return price.movePointRight(2).longValueExact();
    }

    private static String money(long cents) {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }
}

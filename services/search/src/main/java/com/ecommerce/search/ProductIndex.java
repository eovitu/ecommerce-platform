package com.ecommerce.search;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** O índice por trás do alias products. */
@Component
class ProductIndex {

    static final String ALIAS = "products";
    /** Marcam o destaque. Não aparecem em texto digitado, e o que vier no produto é retirado antes. */
    static final char MARK = '\u0001';
    static final char UNMARK = '\u0002';

    private final Elastic elastic;
    private final JsonMapper json;
    private final String definition;

    ProductIndex(Elastic elastic, JsonMapper json) {
        this.elastic = elastic;
        this.json = json;
        try {
            this.definition = new ClassPathResource("elasticsearch/products.json")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException missing) {
            throw new UncheckedIOException(missing);
        }
    }

    Optional<String> live() {
        return elastic.find("GET", "/_alias/" + ALIAS, null)
                .flatMap(found -> found.propertyNames().stream().findFirst());
    }

    boolean exists(String index) {
        return elastic.find("GET", "/" + index + "/_settings", null).isPresent();
    }

    void create(String index) {
        elastic.call("PUT", "/" + index, definition);
    }

    void delete(String index) {
        elastic.find("DELETE", "/" + index, null);
    }

    long count(String index) {
        elastic.call("POST", "/" + index + "/_refresh", null);
        return elastic.call("GET", "/" + index + "/_count", null).get("count").longValue();
    }

    /** Uma operação só: em nenhum momento o alias fica sem índice ou com dois. */
    void publish(String index, String previous) {
        List<Object> actions = new ArrayList<>();
        if (previous != null && !previous.equals(index)) {
            actions.add(Map.of("remove", Map.of("index", previous, "alias", ALIAS)));
        }
        actions.add(Map.of("add", Map.of("index", index, "alias", ALIAS)));
        elastic.call("POST", "/_aliases", Map.of("actions", actions));
        elastic.find("GET", "/" + ALIAS + "-*/_alias", null).ifPresent(all -> all.propertyNames().stream()
                .filter(name -> !name.equals(index)).toList().forEach(this::delete));
    }

    /** Devolve o que o último índice da lista recusou de vez. Repetir a gravação não muda nada. */
    Map<UUID, String> write(Collection<ProductStore.Row> rows, List<String> indices) {
        StringBuilder lines = new StringBuilder();
        for (ProductStore.Row row : rows) {
            for (String index : indices) {
                Map<String, Object> target = Map.of("_index", index, "_id", row.id().toString(),
                        "version", row.revision(), "version_type", "external");
                lines.append(json.writeValueAsString(Map.of(row.active() ? "index" : "delete", target))).append('\n');
                if (row.active()) {
                    lines.append(json.writeValueAsString(document(row))).append('\n');
                }
            }
        }
        JsonNode result = elastic.bulk(lines.toString());
        Map<UUID, String> rejected = new HashMap<>();
        if (!result.path("errors").asBoolean()) {
            return rejected;
        }
        for (JsonNode operation : result.get("items")) {
            JsonNode item = operation.iterator().next();
            int status = item.get("status").intValue();
            if (!item.has("error") || status == 409) {
                continue;
            }
            String reason = item.get("error").path("type").asString() + ": " + item.get("error").path("reason").asString();
            if (status != 400) {
                throw new Elastic.UnavailableException("bulk item " + status + ": " + reason, null);
            }
            if (item.get("_index").asString().equals(indices.getLast())) {
                rejected.put(UUID.fromString(item.get("_id").asString()), reason);
            }
        }
        return rejected;
    }

    private static Map<String, Object> document(ProductStore.Row row) {
        JsonNode data = row.data();
        List<String> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (JsonNode category : data.get("categories")) {
            String id = category.get("id").asString();
            String name = category.get("name").asString();
            ids.add(id);
            names.add(name);
            keys.add(id + "|" + name);
        }
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("id", row.id().toString());
        document.put("name", unmarked(data.get("name").asString()));
        document.put("description", unmarked(data.get("description").asString()));
        document.put("categoryNames", names);
        document.put("categoryIds", ids);
        document.put("categoryKeys", keys);
        document.put("categories", data.get("categories"));
        if (!data.get("images").isEmpty()) {
            document.put("image", data.get("images").get(0));
        }
        document.put("priceCents", new BigDecimal(data.get("price").asString()).movePointRight(2).longValueExact());
        document.put("available", row.available());
        document.put("sold", row.sold());
        document.put("createdAt", data.get("createdAt").asString());
        return document;
    }

    private static String unmarked(String text) {
        return text.replace(MARK, ' ').replace(UNMARK, ' ');
    }
}

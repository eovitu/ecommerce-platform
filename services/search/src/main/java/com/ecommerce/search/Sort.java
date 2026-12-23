package com.ecommerce.search;

import com.ecommerce.platform.web.ApiException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

enum Sort {
    RELEVANCE("_score", "desc"),
    PRICE_ASC("priceCents", "asc"),
    PRICE_DESC("priceCents", "desc"),
    NEWEST("createdAt", "desc"),
    BEST_SELLING("sold", "desc");

    private final String field;
    private final String direction;

    Sort(String field, String direction) {
        this.field = field;
        this.direction = direction;
    }

    static Sort of(String name) {
        return Arrays.stream(values()).filter(sort -> sort.name().toLowerCase().equals(name)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_SORT",
                        "Ordenação inválida", "Use relevance, price_asc, price_desc, newest ou best_selling."));
    }

    /** O id no fim deixa a ordem sempre igual, senão um item se repetiria em duas páginas. */
    List<Object> clause(boolean hasText) {
        Sort first = this == RELEVANCE && !hasText ? NEWEST : this;
        List<Object> order = new ArrayList<>();
        order.add(Map.of(first.field, first.direction));
        if (first == RELEVANCE) {
            order.add(Map.of(BEST_SELLING.field, "desc"));
        } else if (first != NEWEST) {
            order.add(Map.of(NEWEST.field, "desc"));
        }
        order.add(Map.of("id", "asc"));
        return order;
    }
}

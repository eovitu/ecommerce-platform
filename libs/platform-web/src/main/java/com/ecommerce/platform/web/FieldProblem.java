package com.ecommerce.platform.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/** productId e currentPrice são dados para o cliente agir sem ler a mensagem; só aparecem quando há o que dizer. */
public record FieldProblem(String field, String message,
        @JsonInclude(JsonInclude.Include.NON_NULL) UUID productId,
        @JsonInclude(JsonInclude.Include.NON_NULL) String currentPrice) {

    public FieldProblem(String field, String message) {
        this(field, message, null, null);
    }
}

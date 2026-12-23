package com.ecommerce.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record CheckoutRequest(
        @NotEmpty(message = "O pedido deve ter ao menos um item.")
        List<@NotNull(message = "Item inválido.") @Valid CheckoutItem> items) {

    private static final int MAX_ITEMS = 100;

    /** Recusa já na leitura: a validação percorreria a lista toda e geraria um erro por campo de cada item. */
    public CheckoutRequest {
        if (items != null && items.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("too many items");
        }
    }
}

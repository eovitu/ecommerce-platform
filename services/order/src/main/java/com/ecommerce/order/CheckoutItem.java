package com.ecommerce.order;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public record CheckoutItem(
        @NotNull(message = "O produto é obrigatório.") UUID productId,
        @NotNull(message = "A quantidade é obrigatória.")
        @Min(value = 1, message = "A quantidade mínima é 1.")
        @JsonDeserialize(using = StrictDeserializers.Int.class) Integer quantity,
        @NotNull(message = "O preço esperado é obrigatório.")
        @Pattern(regexp = "\\d{1,10}(\\.\\d{1,2})?", message = "Preço inválido: use até 2 casas decimais.")
        @JsonDeserialize(using = StrictDeserializers.Text.class) String expectedUnitPrice) {
}

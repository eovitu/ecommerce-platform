package com.ecommerce.order;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

public record ReplenishmentRequest(
        @NotNull(message = "A quantidade é obrigatória.")
        @Min(value = 1, message = "A quantidade deve ser maior que zero.")
        @JsonDeserialize(using = StrictDeserializers.Int.class) Integer quantity,
        @NotBlank(message = "O motivo é obrigatório.")
        @Size(min = 3, max = 200, message = "O motivo deve ter de 3 a 200 caracteres.")
        // O PostgreSQL recusa o caractere nulo, e sem esta regra o erro viraria 503.
        @Pattern(regexp = "[^\\x00]*", message = "O motivo tem um caractere inválido.") String reason) {
}

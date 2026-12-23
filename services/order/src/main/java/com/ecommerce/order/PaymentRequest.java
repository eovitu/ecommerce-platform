package com.ecommerce.order;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PaymentRequest(
        @NotNull(message = "O método é obrigatório.")
        @Pattern(regexp = "PIX_SIMULADO", message = "Método de pagamento inválido.") String method,
        @NotNull(message = "O cenário é obrigatório.")
        @Pattern(regexp = "APROVAR|RECUSAR|ATRASAR", message = "Cenário inválido.") String scenario) {
}

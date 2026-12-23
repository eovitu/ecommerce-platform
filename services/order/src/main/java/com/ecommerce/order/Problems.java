package com.ecommerce.order;

import com.ecommerce.platform.web.ApiException;
import org.springframework.http.HttpStatus;

final class Problems {

    private Problems() {
    }

    static ApiException validation(String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR", "Dados inválidos", detail);
    }

    static ApiException orderNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Pedido não encontrado",
                "O pedido informado não existe.");
    }

    static ApiException invalidOrderState() {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_ORDER_STATE", "Operação não permitida",
                "O estado atual do pedido não permite esta operação.");
    }
}

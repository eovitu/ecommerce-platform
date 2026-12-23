package com.ecommerce.identity;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record RegisterRequest(
        @PersonName String name,
        @NotBlank(message = "E-mail é obrigatório")
        @Email(message = "E-mail deve ser válido (ex: usuario@example.com)")
        @Size(max = 255, message = "E-mail deve ter no máximo 255 caracteres")
        String email,
        @NewPassword String password,
        @Phone String phone) {

    RegisterRequest {
        email = Emails.normalize(email);
    }
}

package com.ecommerce.identity;

import jakarta.validation.constraints.NotBlank;

record ChangePasswordRequest(
        @NotBlank(message = "Senha atual é obrigatória") @BCryptPasswordLength String currentPassword,
        @NewPassword String newPassword) {
}

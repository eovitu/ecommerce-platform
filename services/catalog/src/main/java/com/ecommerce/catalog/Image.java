package com.ecommerce.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record Image(
        @NotNull(message = "Informe o endereço da imagem.")
        @Size(max = 500, message = "O endereço da imagem deve ter no máximo 500 caracteres.")
        @Pattern(regexp = "(https://|/media/|/api/v1/media/)[^\\s\\x00]+",
                message = "O endereço da imagem deve começar com https://, /media/ ou /api/v1/media/ e não ter espaços.")
        String url,

        @NotBlank(message = "Informe o texto alternativo da imagem.")
        @Size(max = 200, message = "O texto alternativo deve ter no máximo 200 caracteres.")
        @Pattern(regexp = Text.NO_NUL, message = Text.NUL_MESSAGE)
        String alt) {
}

package com.ecommerce.catalog;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CategoryWrite(
        @NotNull(message = "Informe o nome da categoria.")
        @Size(min = 2, max = 80, message = "O nome da categoria deve ter entre 2 e 80 caracteres.")
        @Pattern(regexp = Text.NO_NUL, message = Text.NUL_MESSAGE)
        String name) {

    public CategoryWrite {
        name = Text.strip(name);
    }
}

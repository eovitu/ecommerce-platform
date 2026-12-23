package com.ecommerce.catalog;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record ProductWrite(
        @NotNull(message = "Informe o nome.")
        @Size(min = 2, max = 120, message = "O nome deve ter entre 2 e 120 caracteres.")
        @Pattern(regexp = Text.NO_NUL, message = Text.NUL_MESSAGE)
        String name,

        @NotNull(message = "Informe a descrição.")
        @Size(min = 5, max = 500, message = "A descrição deve ter entre 5 e 500 caracteres.")
        @Pattern(regexp = Text.NO_NUL, message = Text.NUL_MESSAGE)
        String description,

        @Schema(type = "string", example = "349.90")
        @NotNull(message = "Informe o preço.")
        @DecimalMin(value = "0.01", message = "O preço deve ser de no mínimo 0.01.")
        @DecimalMax(value = "9999999999.99", message = "O preço deve ser de no máximo 9999999999.99.")
        @Digits(integer = 10, fraction = 2, message = "O preço deve ter no máximo 2 casas decimais.")
        BigDecimal price,

        @NotNull(message = "Informe ao menos uma categoria.")
        @Size(min = 1, max = 10, message = "Informe de 1 a 10 categorias.")
        List<@NotNull(message = "A categoria não pode ser nula.") UUID> categoryIds,

        @Size(max = ProductService.MAX_IMAGES, message = "Informe no máximo 8 imagens.")
        List<@NotNull(message = "A imagem não pode ser nula.") @Valid Image> images,

        @Schema(description = "Obrigatória no PUT; ignorada no POST.")
        Long version) {

    public ProductWrite {
        name = Text.strip(name);
        description = Text.strip(description);
    }
}

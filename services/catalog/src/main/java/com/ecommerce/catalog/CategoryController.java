package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.CursorPage;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CategoryController {

    private final CategoryRepository categories;

    private final ProductService products;

    CategoryController(CategoryRepository categories, ProductService products) {
        this.categories = categories;
        this.products = products;
    }

    @GetMapping("/api/v1/categories")
    CursorPage<Category> list() {
        return new CursorPage<>(categories.findAll(), null);
    }

    @ApiResponse(responseCode = "409", description = "Categoria repetida")
    @PostMapping("/api/v1/admin/categories")
    @ResponseStatus(HttpStatus.CREATED)
    Category create(@Valid @RequestBody CategoryWrite write) {
        Category category = new Category(UUID.randomUUID(), write.name());
        try {
            categories.insert(category);
        } catch (DuplicateKeyException exception) {
            throw duplicate();
        }
        return category;
    }

    @ApiResponse(responseCode = "409", description = "Categoria repetida")
    @ResponseStatus(HttpStatus.OK)
    @PutMapping("/api/v1/admin/categories/{id}")
    Category rename(@PathVariable UUID id, @Valid @RequestBody CategoryWrite write) {
        Category category = new Category(id, write.name());
        try {
            if (!products.renameCategory(category)) {
                throw notFound();
            }
        } catch (DuplicateKeyException exception) {
            throw duplicate();
        }
        return category;
    }

    @ApiResponse(responseCode = "409", description = "Categoria em uso")
    @DeleteMapping("/api/v1/admin/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        try {
            if (!categories.delete(id)) {
                throw notFound();
            }
        } catch (DataIntegrityViolationException exception) {
            throw new ApiException(HttpStatus.CONFLICT, "CATEGORY_IN_USE", "Categoria em uso",
                    "A categoria não pode ser removida porque há produtos vinculados a ela.");
        }
    }

    private static ApiException duplicate() {
        return new ApiException(HttpStatus.CONFLICT, "CATEGORY_ALREADY_EXISTS", "Categoria repetida",
                "Já existe uma categoria com esse nome.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "Categoria não encontrada",
                "Categoria não encontrada.");
    }
}

package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.CursorPage;
import com.ecommerce.platform.web.FieldProblem;
import com.ecommerce.platform.web.PageLimit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
class ProductController {

    private static final int MAX_IDS = 50;

    private final ProductService products;
    private final CatalogCache cache;

    ProductController(ProductService products, CatalogCache cache) {
        this.products = products;
        this.cache = cache;
    }

    @GetMapping
    CursorPage<ProductResponse> list(@RequestParam(required = false) List<UUID> ids,
            @RequestParam(required = false) UUID category,
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        if (ids != null) {
            return byIds(ids, category, cursor);
        }
        if (cursor == null && PageLimit.of(limit) == PageLimit.DEFAULT) {
            return cache.firstPage(category,
                    () -> products.list(ProductStatus.ACTIVE, category, null, limit, null));
        }
        return products.list(ProductStatus.ACTIVE, category, null, limit, cursor);
    }

    @GetMapping("/{id}")
    ProductResponse get(@PathVariable UUID id) {
        return cache.product(id, () -> products.getActive(id));
    }

    /** Um por um pelo cache do produto; inexistentes e arquivados ficam de fora. */
    private CursorPage<ProductResponse> byIds(List<UUID> ids, UUID category, String cursor) {
        String problem = ids.isEmpty() || ids.size() > MAX_IDS ? "Informe de 1 a " + MAX_IDS + " produtos."
                : category != null || cursor != null ? "Não combine com category nem cursor." : null;
        if (problem != null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR", "Dados inválidos",
                    "Confira os campos informados.")
                    .withErrors(List.of(new FieldProblem("ids", problem)));
        }
        List<ProductResponse> found = ids.stream().distinct().map(this::activeOrNull).filter(Objects::nonNull).toList();
        return new CursorPage<>(found, null);
    }

    private ProductResponse activeOrNull(UUID id) {
        try {
            return get(id);
        } catch (ApiException exception) {
            if (exception.status() != HttpStatus.NOT_FOUND) {
                throw exception;
            }
            return null;
        }
    }
}

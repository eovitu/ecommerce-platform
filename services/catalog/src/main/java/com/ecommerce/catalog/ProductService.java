package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.Cursor;
import com.ecommerce.platform.web.CursorPage;
import com.ecommerce.platform.web.FieldProblem;
import com.ecommerce.platform.web.PageLimit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class ProductService {

    static final int MAX_IMAGES = 8;

    private final ProductRepository products;
    private final CategoryRepository categories;

    private final ProductEvents events;

    private final ReviewRepository reviews;

    ProductService(ProductRepository products, CategoryRepository categories, ProductEvents events,
            ReviewRepository reviews) {
        this.products = products;
        this.categories = categories;
        this.events = events;
        this.reviews = reviews;
    }

    @Transactional(readOnly = true)
    public CursorPage<ProductResponse> list(ProductStatus status, UUID categoryId, String name, Integer limit,
            String cursor) {
        if (name != null && name.indexOf('\0') >= 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR", "Dados inválidos",
                    "Confira os campos informados.")
                    .withErrors(List.of(new FieldProblem("q", Text.NUL_MESSAGE)));
        }
        int size = PageLimit.of(limit);
        List<ProductRepository.Row> rows = products.page(status, categoryId, name, Cursor.decode(cursor), size);
        CursorPage<ProductRepository.Row> page = CursorPage.of(rows, size,
                row -> new Cursor(row.createdAt(), row.id()), row -> row);
        return new CursorPage<>(assemble(page.items()), page.nextCursor());
    }

    @Transactional(readOnly = true)
    public ProductResponse get(UUID id) {
        return assemble(List.of(products.find(id).orElseThrow(ProductService::notFound))).getFirst();
    }

    @Transactional(readOnly = true)
    public ProductResponse getActive(UUID id) {
        ProductResponse product = get(id);
        if (product.status() != ProductStatus.ACTIVE) {
            throw notFound();
        }
        return product;
    }

    /** O mesmo 404 de getActive, sem montar o produto. */
    @Transactional(readOnly = true)
    public void requireActive(UUID id) {
        if (products.find(id).filter(row -> row.status() == ProductStatus.ACTIVE).isEmpty()) {
            throw notFound();
        }
    }

    public ProductResponse create(ProductWrite write) {
        Set<UUID> categoryIds = existingCategories(write);
        UUID id = UUID.randomUUID();
        long version = products.insert(id, write);
        products.replaceLinks(id, categoryIds, images(write));
        events.publish(ProductEvents.UPSERTED, Map.of(id, version));
        return get(id);
    }

    public ProductResponse update(UUID id, ProductWrite write) {
        if (write.version() == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_ERROR", "Dados inválidos",
                    "Confira os campos informados.")
                    .withErrors(List.of(new FieldProblem("version", "Informe a versão do produto.")));
        }
        Set<UUID> categoryIds = existingCategories(write);
        Optional<Long> version = products.update(id, write);
        if (version.isEmpty()) {
            products.find(id).orElseThrow(ProductService::notFound);
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "Produto alterado",
                    "O produto foi alterado por outra pessoa. Carregue de novo antes de salvar.");
        }
        products.replaceLinks(id, categoryIds, images(write));
        events.publish(ProductEvents.UPSERTED, Map.of(id, version.get()));
        return get(id);
    }

    public ProductResponse archive(UUID id) {
        // Categorias antes do produto, na mesma ordem das outras gravações.
        categories.lockOfProduct(id);
        products.archive(id).ifPresent(version -> events.publish(ProductEvents.ARCHIVED, Map.of(id, version)));
        return get(id);
    }

    /** Conferência antes de processar o arquivo; quem garante o limite é a gravação. */
    @Transactional(readOnly = true)
    public void requireRoomForImage(UUID id) {
        if (get(id).images().size() >= MAX_IMAGES) {
            throw imageLimit();
        }
    }

    public ProductResponse addImage(UUID id, Image image) {
        categories.lockOfProduct(id);
        // Subir a versão primeiro trava o produto, e dois envios não passam juntos do limite.
        long version = products.bumpVersion(id).orElseThrow(ProductService::notFound);
        if (!products.appendImage(id, image, MAX_IMAGES)) {
            throw imageLimit();
        }
        events.publish(ProductEvents.UPSERTED, Map.of(id, version));
        return get(id);
    }

    public boolean renameCategory(Category category) {
        if (!categories.rename(category)) {
            return false;
        }
        events.publish(ProductEvents.UPSERTED, products.bumpVersionsIn(category.id()));
        return true;
    }

    private Set<UUID> existingCategories(ProductWrite write) {
        Set<UUID> ids = new LinkedHashSet<>(write.categoryIds());
        if (categories.lockExisting(ids) != ids.size()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "CATEGORY_NOT_FOUND", "Categoria não encontrada",
                    "Uma ou mais categorias informadas não existem.");
        }
        return ids;
    }

    private List<ProductResponse> assemble(List<ProductRepository.Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = rows.stream().map(ProductRepository.Row::id).toList();
        Map<UUID, List<Category>> categoriesOf = products.categoriesOf(ids);
        Map<UUID, List<Image>> imagesOf = products.imagesOf(ids);
        Map<UUID, Rating> ratingOf = reviews.ratingsOf(ids);
        return rows.stream().map(row -> new ProductResponse(row.id(), row.name(), row.description(), row.price(),
                row.status(), row.version(), categoriesOf.getOrDefault(row.id(), List.of()),
                imagesOf.getOrDefault(row.id(), List.of()), row.createdAt(), row.updatedAt(), row.available(),
                ratingOf.get(row.id()))).toList();
    }

    private static List<Image> images(ProductWrite write) {
        return write.images() == null ? List.of() : write.images();
    }

    private static ApiException imageLimit() {
        return new ApiException(HttpStatus.CONFLICT, "IMAGE_LIMIT", "Limite de imagens",
                "Cada produto aceita no máximo " + MAX_IMAGES + " imagens.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Produto não encontrado",
                "Produto não encontrado.");
    }
}

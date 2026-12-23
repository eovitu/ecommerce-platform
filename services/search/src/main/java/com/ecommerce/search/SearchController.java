package com.ecommerce.search;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.PageLimit;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/search")
class SearchController {

    record Suggestions(List<SearchService.Suggestion> items) {
    }

    private static final int DEEPEST = 10_000;
    private static final Logger log = LoggerFactory.getLogger(SearchController.class);

    private final SearchService search;

    SearchController(SearchService search) {
        this.search = search;
    }

    @GetMapping
    SearchResult search(
            @RequestParam(required = false)
            @Size(max = 100, message = "A busca deve ter até 100 caracteres.") String q,
            @RequestParam(required = false) UUID category,
            @RequestParam(required = false) @Schema(type = "string", example = "10.00")
            @DecimalMin(value = "0", message = "O preço não pode ser negativo.")
            @Digits(integer = 10, fraction = 2, message = "O preço deve ter até 2 casas decimais.") BigDecimal minPrice,
            @RequestParam(required = false) @Schema(type = "string", example = "500.00")
            @DecimalMin(value = "0", message = "O preço não pode ser negativo.")
            @Digits(integer = 10, fraction = 2, message = "O preço deve ter até 2 casas decimais.") BigDecimal maxPrice,
            @RequestParam(defaultValue = "false") boolean inStock,
            @RequestParam(defaultValue = "relevance") @Parameter(schema = @Schema(allowableValues = {
                "relevance", "price_asc", "price_desc", "newest", "best_selling"})) String sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(required = false) Integer size) {
        int limit = PageLimit.of(size);
        if (page < 1 || (long) page * limit > DEEPEST) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_PAGE", "Página inválida",
                    "A busca mostra até " + DEEPEST + " resultados. Use os filtros para chegar aos demais.");
        }
        Sort order = Sort.of(sort);
        String text = q == null || q.isBlank() ? null : q.strip();
        try {
            return search.search(new SearchService.Filters(text, category, minPrice, maxPrice, inStock), order,
                    page, limit);
        } catch (Elastic.UnavailableException away) {
            throw unavailable(away);
        }
    }

    @GetMapping("/suggest")
    Suggestions suggest(@RequestParam
            @Size(min = 2, max = 100, message = "Digite de 2 a 100 caracteres.") String q) {
        try {
            return new Suggestions(search.suggest(q));
        } catch (Elastic.UnavailableException away) {
            throw unavailable(away);
        }
    }

    private static ApiException unavailable(Elastic.UnavailableException away) {
        log.warn("search_unavailable cause={}", away.getMessage());
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH_UNAVAILABLE", "Busca indisponível",
                "A busca está fora do ar. As categorias continuam funcionando.");
    }
}

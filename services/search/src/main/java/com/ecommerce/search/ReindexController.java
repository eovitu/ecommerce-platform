package com.ecommerce.search;

import com.ecommerce.platform.web.ApiException;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/search/reindex")
class ReindexController {

    record ReindexStatus(String status, String index, long copied, Instant startedAt, @Nullable Instant finishedAt,
            long pending, long rejected) {
    }

    private final Reindex reindex;
    private final ProductStore products;

    ReindexController(Reindex reindex, ProductStore products) {
        this.reindex = reindex;
        this.products = products;
    }

    @ApiResponse(responseCode = "409", description = "Já há uma reindexação em andamento")
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    ReindexStatus start() {
        if (!reindex.start()) {
            throw new ApiException(HttpStatus.CONFLICT, "REINDEX_RUNNING", "Reindexação em andamento",
                    "Espere a reindexação atual terminar.");
        }
        return status();
    }

    @ApiResponse(responseCode = "404", description = "Nenhuma reindexação foi feita")
    @ResponseStatus(HttpStatus.OK)
    @GetMapping
    ReindexStatus status() {
        Reindex.Run run = reindex.latest().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                "Não encontrado", "Nenhuma reindexação foi feita ainda."));
        ProductStore.Totals totals = products.totals();
        return new ReindexStatus(run.status(), run.index(), run.copied(), run.startedAt(), run.finishedAt(),
                totals.pending(), totals.rejected());
    }
}

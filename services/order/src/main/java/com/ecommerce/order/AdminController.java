package com.ecommerce.order;

import com.ecommerce.platform.web.CurrentUser;
import com.ecommerce.platform.web.CursorPage;
import com.ecommerce.platform.web.PageLimit;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private static final Instant MAX_PERIOD = Instant.parse("9999-01-01T00:00:00Z");

    private static final int MAX_SEARCH = 255;

    private final OrderQueries orders;
    private final AdminOrderService admin;
    private final StockService stock;
    private final SalesQueries sales;

    public AdminController(OrderQueries orders, AdminOrderService admin, StockService stock, SalesQueries sales) {
        this.sales = sales;
        this.orders = orders;
        this.admin = admin;
        this.stock = stock;
    }

    @GetMapping("/orders")
    public CursorPage<AdminOrderResponse> orders(@RequestParam(required = false) OrderStatus status,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        checkPeriod(from);
        checkPeriod(to);
        return orders.listForAdmin(status, from, to, search(q), cursor, PageLimit.of(limit));
    }

    @GetMapping("/orders/{id}")
    public AdminOrderResponse order(@PathVariable UUID id) {
        return orders.getForAdmin(id);
    }

    @ApiResponse(responseCode = "409", description = "O estado do pedido não permite")
    @ResponseStatus(HttpStatus.OK)
    @PostMapping("/orders/{id}/ship")
    public AdminOrderResponse ship(@PathVariable UUID id) {
        return admin.ship(id);
    }

    @ApiResponse(responseCode = "409", description = "O estado do pedido não permite")
    @ResponseStatus(HttpStatus.OK)
    @PostMapping("/orders/{id}/deliver")
    public AdminOrderResponse deliver(@PathVariable UUID id) {
        return admin.deliver(id);
    }

    @ApiResponse(responseCode = "409", description = "O estado do pedido não permite")
    @ResponseStatus(HttpStatus.OK)
    @PostMapping("/orders/{id}/refund")
    public AdminOrderResponse refund(@PathVariable UUID id) {
        return admin.refund(id);
    }

    @GetMapping("/stock")
    public CursorPage<StockItem> stock(@RequestParam(required = false) String q,
            @RequestParam(required = false) StockLevel level,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        return stock.list(search(q), level, includeArchived, cursor, PageLimit.of(limit));
    }

    @GetMapping("/stock/{productId}/replenishments")
    public CursorPage<ReplenishmentView> replenishments(@PathVariable UUID productId,
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        return stock.replenishments(productId, cursor, PageLimit.of(limit));
    }

    @GetMapping("/sales")
    public SalesResponse sales(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return sales.report(from, to);
    }

    @ApiResponse(responseCode = "409", description = "Chave de idempotência usada com outro corpo")
    @ResponseStatus(HttpStatus.OK)
    @PostMapping("/stock/{productId}/replenishments")
    public ResponseEntity<StockResponse> replenish(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID productId,
            @Parameter(required = true)
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ReplenishmentRequest request) {
        return OrderController.respond(stock.replenish(productId, key, request, CurrentUser.from(jwt).id()));
    }

    /** Texto de busca sem espaços nas pontas; vazio é o mesmo que não buscar. */
    private static String search(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        if (q.length() > MAX_SEARCH || q.indexOf(0) >= 0) {
            throw Problems.validation("Busca inválida.");
        }
        return q.strip();
    }

    private static void checkPeriod(Instant instant) {
        if (instant != null && (instant.isBefore(Instant.EPOCH) || instant.isAfter(MAX_PERIOD))) {
            throw Problems.validation("Período inválido.");
        }
    }
}

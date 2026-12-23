package com.ecommerce.order;

import com.ecommerce.platform.web.CurrentUser;
import com.ecommerce.platform.web.CursorPage;
import com.ecommerce.platform.web.PageLimit;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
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
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final CheckoutService checkout;
    private final PaymentService payments;
    private final OrderQueries orders;

    public OrderController(CheckoutService checkout, PaymentService payments, OrderQueries orders) {
        this.checkout = checkout;
        this.payments = payments;
        this.orders = orders;
    }

    @ApiResponse(responseCode = "409", description = "Estoque, preço, limite de pedidos ou chave de idempotência")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<OrderResponse> create(@AuthenticationPrincipal Jwt jwt,
            @Parameter(required = true)
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CheckoutRequest request) {
        return respond(checkout.checkout(CurrentUser.from(jwt), key, request));
    }

    @GetMapping
    public CursorPage<OrderResponse> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Integer limit, @RequestParam(required = false) String cursor) {
        return orders.list(CurrentUser.from(jwt).id(), cursor, PageLimit.of(limit));
    }

    @GetMapping("/{id}")
    public OrderResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return orders.get(id, CurrentUser.from(jwt).id());
    }

    @ApiResponse(responseCode = "409", description = "Estado do pedido, pagamento em andamento ou chave de idempotência")
    @PostMapping("/{id}/payments")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResponseEntity<PaymentAccepted> pay(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @Parameter(required = true)
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PaymentRequest request) {
        return respond(payments.request(CurrentUser.from(jwt), id, key, request));
    }

    static <T> ResponseEntity<T> respond(IdempotencyStore.Stored<T> stored) {
        var response = ResponseEntity.status(stored.status());
        if (stored.replayed()) {
            response.header("Idempotency-Replayed", "true");
        }
        return response.body(stored.body());
    }
}

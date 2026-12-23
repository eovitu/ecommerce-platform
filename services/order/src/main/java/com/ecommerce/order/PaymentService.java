package com.ecommerce.order;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.CurrentUser;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PaymentService {

    private static final String OPERATION = "PAYMENT";

    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final IdempotencyStore idempotency;
    private final Duration delay;

    public PaymentService(JdbcClient db, TransactionTemplate transaction, IdempotencyStore idempotency,
            @Value("${payments.simulator.delay}") Duration delay) {
        this.db = db;
        this.transaction = transaction;
        this.idempotency = idempotency;
        this.delay = delay;
    }

    public IdempotencyStore.Stored<PaymentAccepted> request(CurrentUser user, UUID orderId, String key,
            PaymentRequest request) {
        IdempotencyStore.requireKey(key);
        String hash = IdempotencyStore.hash(orderId + ":" + request.method() + ":" + request.scenario());
        var stored = idempotency.find(user.id(), OPERATION, key, hash, PaymentAccepted.class);
        if (stored.isPresent()) {
            return stored.get();
        }
        return transaction.execute(status -> idempotency
                .claim(user.id(), OPERATION, key, hash, PaymentAccepted.class)
                .orElseGet(() -> idempotency.save(user.id(), OPERATION, key, HttpStatus.ACCEPTED.value(),
                        create(user.id(), orderId, request))));
    }

    private PaymentAccepted create(UUID userId, UUID orderId, PaymentRequest request) {
        boolean payable = db.sql("""
                        SELECT status = 'AGUARDANDO_PAGAMENTO' AND expires_at > now() FROM orders
                        WHERE id = :id AND user_id = :user FOR NO KEY UPDATE
                        """)
                .param("id", orderId).param("user", userId)
                .query(Boolean.class).optional().orElseThrow(Problems::orderNotFound);
        if (!payable) {
            throw Problems.invalidOrderState();
        }
        int pending = db.sql("SELECT count(*) FROM payment_attempt WHERE order_id = :id AND status = 'PENDENTE'")
                .param("id", orderId).query(Integer.class).single();
        if (pending > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_IN_PROGRESS", "Pagamento em andamento",
                    "Aguarde o resultado da tentativa anterior.");
        }
        UUID attemptId = UUID.randomUUID();
        String processAfter = "ATRASAR".equals(request.scenario())
                ? "(SELECT expires_at + interval '5 seconds' FROM orders WHERE id = :order)"
                : "now() + make_interval(secs => :delay)";
        db.sql("""
                        INSERT INTO payment_attempt (id, order_id, method, scenario, status, process_after)
                        VALUES (:id, :order, :method, :scenario, 'PENDENTE', %s)
                        """.formatted(processAfter))
                .param("id", attemptId).param("order", orderId).param("method", request.method())
                .param("scenario", request.scenario()).param("delay", delay.toMillis() / 1000.0).update();
        return new PaymentAccepted(attemptId, "PENDENTE");
    }
}

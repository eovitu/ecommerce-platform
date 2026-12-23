package com.ecommerce.order;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "orders.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class Schedulers {

    private final PaymentSettlementWorker settlement;
    private final ExpirationWorker expiration;

    private final IdempotencyStore idempotency;

    public Schedulers(PaymentSettlementWorker settlement, ExpirationWorker expiration, IdempotencyStore idempotency) {
        this.idempotency = idempotency;
        this.settlement = settlement;
        this.expiration = expiration;
    }

    @Scheduled(fixedDelayString = "${payments.simulator.poll-delay}")
    void settlePayments() {
        settlement.settleDue();
    }

    @Scheduled(fixedDelayString = "${orders.expiration.delay}")
    void expireOrders() {
        expiration.expireDue();
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    void purgeIdempotencyKeys() {
        idempotency.purgeExpired();
    }
}

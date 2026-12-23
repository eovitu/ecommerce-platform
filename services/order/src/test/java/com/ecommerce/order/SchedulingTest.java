package com.ecommerce.order;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"orders.scheduling.enabled=true", "orders.expiration.delay=100ms",
        "payments.simulator.poll-delay=100ms", "payments.simulator.delay=0s"})
@DirtiesContext
class SchedulingTest extends IntegrationTest {

    @Test
    void schedulersSettlePaymentsAndExpireOrders() {
        UUID user = UUID.randomUUID();
        UUID product = product("10.00", 5);
        UUID paid = place(user, product, 1);
        UUID abandoned = place(user, product, 2);

        attempt(user, paid, "APROVAR");
        expireIn(abandoned, "-1 second");

        await().atMost(Duration.ofSeconds(15)).until(() -> db
                .sql("SELECT count(*) FROM orders WHERE status IN ('PAGO', 'CANCELADO')")
                .query(Integer.class).single() == 2);
        assertOrder(paid, "PAGO", "CONFIRMADO", "CONSUMIDA");
        assertOrder(abandoned, "CANCELADO", "CANCELADO", "EXPIRADA");
        assertStock(product, 4, 0);
    }
}

package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class ConcurrencyTest extends IntegrationTest {

    @org.springframework.beans.factory.annotation.Autowired
    javax.sql.DataSource dataSource;

    @Test
    void twoHundredBuyersForTheLastUnit() {
        UUID product = product("10.00", 1);
        String body = cart(item(product, 1, "10.00"));

        List<Result> results = together(IntStream.range(0, 200)
                .<Callable<Result>>mapToObj(i -> () -> checkout(UUID.randomUUID(), key(), body))
                .toList());

        assertEquals(1, results.stream().filter(r -> r.status() == 201).count());
        assertEquals(199, results.stream().filter(r -> r.status() == 409 && r.code().equals("OUT_OF_STOCK")).count());
        assertStock(product, 1, 1);
        assertEquals(1, count("orders"));
        assertEquals(1, count("payment"));
        assertEquals(1, count("stock_reservation"));
        assertEquals(1, count("idempotency_key"));
        assertEquals(1, count("outbox_event WHERE type = 'order.created'"));
        assertEquals(List.of("false:1"), events(product));
        assertEquals(2, count("outbox_event"));
    }

    /** Os ids cruzam o bit de sinal: a ordem de UUID.compareTo seria o contrário da ordem do banco. */
    @Test
    void oppositeItemOrdersAndExpirationDoNotDeadlock() {
        UUID low = product(UUID.fromString("7fffffff-0000-4000-8000-000000000000"), "10.00", 200);
        UUID high = product(UUID.fromString("80000000-0000-4000-8000-000000000000"), "20.00", 200);
        for (int index = 0; index < 20; index++) {
            Result result = checkout(UUID.randomUUID(), key(),
                    cart(item(low, 1, "10.00"), item(high, 1, "20.00")));
            assertEquals(201, result.status(), result.body());
        }
        db.sql("UPDATE orders SET expires_at = now() - interval '1 second'").update();
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int index = 0; index < 50; index++) {
            String body = index % 2 == 0
                    ? cart(item(low, 1, "10.00"), item(high, 1, "20.00"))
                    : cart(item(high, 1, "20.00"), item(low, 1, "10.00"));
            tasks.add(() -> checkout(UUID.randomUUID(), key(), body).status());
        }
        tasks.add(() -> expiration.expireDue());

        List<Integer> results = together(tasks);

        assertEquals(50, results.stream().filter(status -> status == 201).count(), results.toString());
        assertEquals(20, results.getLast());
        assertStock(low, 200, 50);
        assertStock(high, 200, 50);
        assertEquals(70, count("orders"));
    }

    @RepeatedTest(3)
    void twentyRequestsWithOneKeyCreateOneOrder() {
        UUID product = product("10.00", 100);
        UUID user = UUID.randomUUID();
        String key = key();
        String body = cart(item(product, 2, "10.00"));

        List<Result> results = together(IntStream.range(0, 20)
                .<Callable<Result>>mapToObj(i -> () -> checkout(user, key, body))
                .toList());

        assertTrue(results.stream().allMatch(r -> r.status() == 201), results.toString());
        // serverTime é o relógio de cada resposta; o resto é o pedido gravado.
        assertEquals(1, results.stream().map(Result::json)
                .peek(order -> ((tools.jackson.databind.node.ObjectNode) order).remove("serverTime"))
                .distinct().count());
        assertEquals(19, results.stream().filter(r -> "true".equals(r.replayed())).count());
        assertEquals(1, count("orders"));
        assertStock(product, 100, 2);
    }

    /** O preço muda enquanto a primeira tentativa ainda não terminou. A repetição recebe o pedido, não a recusa. */
    @Test
    void retryWaitsForTheFirstAttemptBeforeCheckingPrices() throws Exception {
        UUID product = product("10.00", 5);
        UUID user = UUID.randomUUID();
        String key = key();
        String body = cart(item(product, 1, "10.00"));
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
                var blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.createStatement()) {
                statement.execute("SELECT * FROM stock FOR UPDATE");
            }
            var first = pool.submit(() -> checkout(user, key, body));
            waitForLocks(1);
            db.sql("UPDATE product_replica SET price = 12").update();
            var retry = pool.submit(() -> checkout(user, key, body));
            waitForLocks(2);
            blocker.rollback();

            assertEquals(201, first.get().status(), first.get().body());
            assertEquals(201, retry.get().status(), retry.get().body());
            assertEquals("true", retry.get().replayed());
        }
    }

    private void waitForLocks(int expected) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (db.sql("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                    + "AND wait_event_type = 'Lock'").query(Integer.class).single() >= expected) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("ninguém ficou esperando");
    }

    @Test
    void eightParallelCheckoutsOfOneUserStopAtFive() {
        UUID product = product("10.00", 100);
        UUID user = UUID.randomUUID();
        String body = cart(item(product, 1, "10.00"));

        List<Result> results = together(IntStream.range(0, 8)
                .<Callable<Result>>mapToObj(i -> () -> checkout(user, key(), body))
                .toList());

        assertEquals(5, results.stream().filter(r -> r.status() == 201).count());
        assertEquals(3, results.stream().filter(r -> r.code().equals("ORDER_LIMIT_EXCEEDED")).count());
        assertEquals(5, count("orders"));
        assertStock(product, 100, 5);
    }

    /**
     * Poucas unidades e muitos movimentos, para a disponibilidade cruzar o zero várias vezes. Os eventos de cada
     * produto, na ordem da versão, precisam alternar e terminar no estado real do estoque.
     */
    @Test
    void lastAvailabilityEventMatchesTheStockAfterAConcurrentMix() {
        List<UUID> products = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            UUID product = UUID.randomUUID();
            replica(product, "Produto " + index, "10.00", "ACTIVE");
            assertEquals(200, replenish(product, 2).status());
            products.add(product);
        }
        Random random = new Random(42);
        for (int round = 0; round < 15; round++) {
            List<Callable<Object>> tasks = new ArrayList<>();
            for (int index = 0; index < 10; index++) {
                List<String> items = new ArrayList<>();
                for (UUID product : products) {
                    if (random.nextBoolean()) {
                        items.add(item(product, 1 + random.nextInt(2), "10.00"));
                    }
                }
                if (items.isEmpty()) {
                    items.add(item(products.getFirst(), 1, "10.00"));
                }
                String body = cart(items.toArray(String[]::new));
                tasks.add(() -> checkout(UUID.randomUUID(), key(), body).status());
            }
            UUID restocked = products.get(random.nextInt(products.size()));
            tasks.add(() -> replenish(restocked, 1).status());
            for (UUID order : db.sql("SELECT id FROM orders WHERE status = 'AGUARDANDO_PAGAMENTO'")
                    .query(UUID.class).list()) {
                int fate = random.nextInt(3);
                if (fate == 0) {
                    expireIn(order, "-1 second");
                } else if (fate == 1) {
                    UUID user = db.sql("SELECT user_id FROM orders WHERE id = :id").param("id", order)
                            .query(UUID.class).single();
                    pay(user, order, key(), "APROVAR");
                }
            }
            db.sql("UPDATE payment_attempt SET process_after = now() WHERE status = 'PENDENTE'").update();
            tasks.add(() -> expiration.expireDue());
            tasks.add(() -> settlement.settleDue());

            together(tasks);

            products.forEach(this::assertEventsFollowTheStock);
        }
        assertTrue(count("outbox_event WHERE type = 'stock.availability_changed'") > 10);
        assertEquals(count("orders"), count("outbox_event WHERE type = 'order.created'"));
        assertEquals(count("orders WHERE status = 'PAGO'"), count("outbox_event WHERE type = 'order.paid'"));
        assertEquals(count("orders WHERE status = 'CANCELADO'"),
                count("outbox_event WHERE type = 'order.cancelled'"));
    }

    private void assertEventsFollowTheStock(UUID product) {
        boolean available = db.sql("SELECT total_quantity > reserved_quantity FROM stock WHERE product_id = :id")
                .param("id", product).query(Boolean.class).single();
        List<String> events = events(product);
        for (int index = 0; index < events.size(); index++) {
            assertTrue(events.get(index).startsWith(index % 2 == 0 ? "true:" : "false:"), events.toString());
        }
        assertTrue(events.getLast().startsWith(available + ":"), available + " " + events);
    }

    private Result replenish(UUID product, int quantity) {
        return send(asAdmin(post("/api/v1/admin/stock/" + product + "/replenishments"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":" + quantity + ",\"reason\":\"Reposição\"}"));
    }

    @Test
    void replenishmentAndCheckoutTogetherKeepTotalsCorrect() {
        UUID product = product("10.00", 5);
        List<Callable<Result>> tasks = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            tasks.add(() -> checkout(UUID.randomUUID(), key(), cart(item(product, 1, "10.00"))));
            tasks.add(() -> send(asAdmin(post("/api/v1/admin/stock/" + product + "/replenishments"))
                    .header("Idempotency-Key", key())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":2,\"reason\":\"Reposição\"}")));
        }

        List<Result> results = together(tasks);

        assertTrue(results.stream().allMatch(r -> r.status() < 300), results.toString());
        assertStock(product, 15, 5);
        assertEquals(5, count("stock_replenishment"));
    }

    @Test
    void concurrentPaymentRequestsLeaveOnePendingAttempt() {
        UUID user = UUID.randomUUID();
        UUID order = place(user, product("10.00", 5), 1);

        List<Result> results = together(IntStream.range(0, 10)
                .<Callable<Result>>mapToObj(i -> () -> pay(user, order, key(), "APROVAR"))
                .toList());

        assertEquals(1, results.stream().filter(r -> r.status() == 202).count(), results.toString());
        assertEquals(9, results.stream().filter(r -> r.code().equals("PAYMENT_IN_PROGRESS")).count());
        assertEquals(1, count("payment_attempt"));
    }

    @Test
    void concurrentSettlementSellsOnce() {
        UUID user = UUID.randomUUID();
        UUID product = product("10.00", 5);
        UUID order = place(user, product, 2);
        place(UUID.randomUUID(), product, 3);
        UUID attempt = attempt(user, order, "APROVAR");
        makeDue(attempt);

        List<Boolean> results = together(IntStream.range(0, 8)
                .<Callable<Boolean>>mapToObj(i -> () -> settlement.settle(attempt, order))
                .toList());

        assertEquals(1, results.stream().filter(settled -> settled).count());
        assertOrder(order, "PAGO", "CONFIRMADO", "CONSUMIDA");
        assertStock(product, 3, 3);
    }

    @Test
    void twoExpirationWorkersReturnTheStockOnce() {
        for (int round = 0; round < 20; round++) {
            clean();
            UUID product = product("10.00", 5);
            UUID order = place(UUID.randomUUID(), product, 2);
            place(UUID.randomUUID(), product, 3);
            expireIn(order, "-1 second");

            List<Integer> expired = together(List.<Callable<Integer>>of(
                    () -> expiration.expireDue(), () -> expiration.expireDue()));

            assertEquals(1, expired.stream().mapToInt(Integer::intValue).sum());
            assertOrder(order, "CANCELADO", "CANCELADO", "EXPIRADA");
            assertStock(product, 5, 3);
        }
    }

    /**
     * A validade varia em torno do instante da corrida. As voltas com -1 s e +1 min garantem que os dois
     * desfechos legais aparecem; as demais deixam o relógio do banco decidir.
     */
    @Test
    void expirationRacingWithApprovalNeverBothSellsAndReturns() {
        String[] offsets = {"-1 second", "-5 milliseconds", "0", "3 milliseconds", "6 milliseconds",
                "10 milliseconds", "15 milliseconds", "25 milliseconds", "50 milliseconds", "1 minute"};
        Set<String> outcomes = new HashSet<>();
        for (int round = 0; round < 50; round++) {
            clean();
            UUID user = UUID.randomUUID();
            UUID product = product("10.00", 5);
            UUID order = place(user, product, 2);
            place(UUID.randomUUID(), product, 3);
            UUID attempt = attempt(user, order, "APROVAR");
            makeDue(attempt);
            expireIn(order, offsets[round % offsets.length]);

            together(List.<Callable<Boolean>>of(
                    () -> settlement.settle(attempt, order), () -> expiration.expire(order)));
            // Quem encontrou o pedido ocupado desiste; a volta seguinte do worker conclui.
            settlement.settleDue();

            String status = db.sql("SELECT status FROM orders WHERE id = :id").param("id", order)
                    .query(String.class).single();
            outcomes.add(status);
            if (status.equals("PAGO")) {
                assertOrder(order, "PAGO", "CONFIRMADO", "CONSUMIDA");
                assertStock(product, 3, 3);
                assertEquals(List.of("order.created:0", "order.paid:1"), events(order));
                assertEquals(List.of("false:2"), events(product));
            } else {
                assertOrder(order, "RECONCILIACAO_PENDENTE", "RECONCILIACAO_PENDENTE", "EXPIRADA");
                assertStock(product, 5, 3);
                // Versão 2: a expiração cancelou antes do pagamento chegar. Versão 1: o pagamento chegou antes.
                long version = db.sql("SELECT version FROM orders WHERE id = :id").param("id", order)
                        .query(Long.class).single();
                assertEquals(version == 2
                        ? List.of("order.created:0", "order.cancelled:1", "order.payment_late:2")
                        : List.of("order.created:0", "order.payment_late:1"), events(order));
                assertEquals(List.of("false:2", "true:3"), events(product));
            }
        }
        assertEquals(Set.of("PAGO", "RECONCILIACAO_PENDENTE"), outcomes);
    }
}

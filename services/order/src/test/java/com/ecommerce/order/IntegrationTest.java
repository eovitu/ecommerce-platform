package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.ecommerce.platform.test.PostgresTestConfiguration;
import com.ecommerce.platform.test.TestJwtConfiguration;
import com.ecommerce.platform.test.TestTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sem Redis: estes testes também provam que a compra não depende dele. */
@SpringBootTest(properties = {"orders.scheduling.enabled=false", "spring.kafka.listener.auto-startup=false",
        "spring.data.redis.port=1"})
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
@Timeout(180)
abstract class IntegrationTest {

    static final JsonMapper JSON = JsonMapper.builder().build();

    record Result(int status, String body, String replayed) {

        JsonNode json() {
            return JSON.readTree(body);
        }

        String code() {
            return json().path("code").asString();
        }
    }

    @Autowired
    MockMvc http;
    @Autowired
    JdbcClient db;
    @Autowired
    PaymentSettlementWorker settlement;
    @Autowired
    ExpirationWorker expiration;

    @BeforeEach
    void clean() {
        db.sql("""
                TRUNCATE stock_replenishment, idempotency_key, checkout_guard, stock_reservation, payment_attempt,
                         payment, order_item, orders, stock, product_replica, outbox_event, processed_event
                """).update();
    }

    void replica(UUID id, String name, String price, String status) {
        db.sql("""
                INSERT INTO product_replica (product_id, name, price, status, version, updated_at)
                VALUES (:id, :name, CAST(:price AS numeric), :status, 0, now())
                ON CONFLICT (product_id) DO UPDATE SET name = :name, price = CAST(:price AS numeric), status = :status
                """).param("id", id).param("name", name).param("price", price).param("status", status).update();
    }

    UUID product(String price, int stock) {
        return product(UUID.randomUUID(), price, stock);
    }

    UUID product(UUID id, String price, int stock) {
        replica(id, "Produto " + id, price, "ACTIVE");
        db.sql("INSERT INTO stock (product_id, total_quantity) VALUES (:id, :total)")
                .param("id", id).param("total", stock).update();
        return id;
    }

    static String key() {
        return UUID.randomUUID().toString();
    }

    static String item(UUID product, Object quantity, String price) {
        return "{\"productId\":\"" + product + "\",\"quantity\":" + quantity + ",\"expectedUnitPrice\":\""
                + price + "\"}";
    }

    static String cart(String... items) {
        return "{\"items\":[" + String.join(",", items) + "]}";
    }

    Result send(MockHttpServletRequestBuilder request) {
        try {
            var response = http.perform(request).andReturn().getResponse();
            response.setCharacterEncoding("UTF-8");
            return new Result(response.getStatus(), response.getContentAsString(),
                    response.getHeader("Idempotency-Replayed"));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, UUID user) {
        return request.header("Authorization", "Bearer " + TestTokens.user(user));
    }

    static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + TestTokens.admin(UUID.randomUUID()));
    }

    Result checkout(UUID user, String key, String body) {
        return send(as(post("/api/v1/orders"), user).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    Result pay(UUID user, UUID order, String key, String scenario) {
        return send(as(post("/api/v1/orders/" + order + "/payments"), user).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"PIX_SIMULADO\",\"scenario\":\"" + scenario + "\"}"));
    }

    Result order(UUID user, UUID order) {
        return send(as(get("/api/v1/orders/" + order), user));
    }

    /** Pedido de uma unidade, criado pela API. */
    UUID place(UUID user, UUID product, int quantity) {
        String price = db.sql("SELECT price::text FROM product_replica WHERE product_id = :id").param("id", product)
                .query(String.class).single();
        Result result = checkout(user, key(), cart(item(product, quantity, price)));
        assertEquals(201, result.status(), result.body());
        return UUID.fromString(result.json().get("id").asString());
    }

    UUID attempt(UUID user, UUID order, String scenario) {
        Result result = pay(user, order, key(), scenario);
        assertEquals(202, result.status(), result.body());
        return UUID.fromString(result.json().get("attemptId").asString());
    }

    void makeDue(UUID attempt) {
        db.sql("UPDATE payment_attempt SET process_after = now() - interval '1 second' WHERE id = :id")
                .param("id", attempt).update();
    }

    void expireIn(UUID order, String interval) {
        db.sql("""
                WITH o AS (UPDATE orders SET expires_at = now() + CAST(:interval AS interval)
                           WHERE id = :id RETURNING id, expires_at)
                UPDATE stock_reservation r SET expires_at = o.expires_at FROM o WHERE r.order_id = o.id
                """).param("interval", interval).param("id", order).update();
    }

    /** Eventos do agregado na ordem da versão, no formato "tipo:versão" ou "disponível:versão". */
    List<String> events(UUID aggregate) {
        return db.sql("""
                        SELECT coalesce(payload->'data'->>'available', type) || ':' || (payload->>'aggregateVersion')
                        FROM outbox_event WHERE aggregateid = :id
                        ORDER BY CAST(payload->>'aggregateVersion' AS bigint), created_at
                        """)
                .param("id", aggregate.toString()).query(String.class).list();
    }

    long stockVersion(UUID product) {
        return db.sql("SELECT version FROM stock WHERE product_id = :id").param("id", product)
                .query(Long.class).single();
    }

    int count(String table) {
        return db.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }

    void assertStock(UUID product, int total, int reserved) {
        String actual = db.sql("SELECT total_quantity || '/' || reserved_quantity FROM stock WHERE product_id = :id")
                .param("id", product).query(String.class).single();
        assertEquals(total + "/" + reserved, actual, "total/reserved");
    }

    void assertOrder(UUID order, String status, String payment, String reservations) {
        String actual = db.sql("""
                SELECT o.status || ' ' || p.status || ' ' ||
                       (SELECT string_agg(DISTINCT r.status, ',') FROM stock_reservation r WHERE r.order_id = o.id)
                FROM orders o JOIN payment p ON p.order_id = o.id WHERE o.id = :id
                """).param("id", order).query(String.class).single();
        assertEquals(status + " " + payment + " " + reservations, actual);
    }

    /** Uma thread por tarefa, todas soltas ao mesmo tempo. */
    static <T> List<T> together(List<? extends Callable<T>> tasks) {
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return task.call();
                }));
            }
            ready.await();
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(90, TimeUnit.SECONDS));
            }
            return results;
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}

package com.ecommerce.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.test.PostgresTestConfiguration;
import com.ecommerce.platform.test.TestJwtConfiguration;
import com.ecommerce.platform.test.TestTokens;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sem Redis: estes testes também provam que o serviço funciona sem ele. */
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "spring.data.redis.port=1",
        "catalog.media-dir=target/test-media"})
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, SqlCounter.class})
abstract class ApiTest {

    static final String PRODUCTS = "/api/v1/products";
    static final String ADMIN_PRODUCTS = "/api/v1/admin/products";
    static final String ADMIN_CATEGORIES = "/api/v1/admin/categories";

    @Autowired
    MockMvc http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DataSource dataSource;

    @Autowired
    JsonMapper json;

    @BeforeEach
    void emptyDatabase() {
        jdbc.sql("TRUNCATE review, product_category, product_image, product, category, outbox_event, "
                + "processed_event, product_availability").update();
    }

    static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.admin(UUID.randomUUID()));
    }

    static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.user(UUID.randomUUID()));
    }

    MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object body) {
        return request.contentType(MediaType.APPLICATION_JSON)
                .content(body instanceof String text ? text : json.writeValueAsString(body));
    }

    JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    String category(String name) throws Exception {
        return read(http.perform(asAdmin(body(post(ADMIN_CATEGORIES), Map.of("name", name))))
                .andExpect(status().isCreated())).get("id").asString();
    }

    static Map<String, Object> productBody(String name, String... categoryIds) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("description", "Descrição de teste");
        body.put("price", "10.50");
        body.put("categoryIds", List.of(categoryIds));
        body.put("images", List.of());
        return body;
    }

    JsonNode create(Map<String, Object> body) throws Exception {
        return read(http.perform(asAdmin(body(post(ADMIN_PRODUCTS), body))).andExpect(status().isCreated()));
    }

    String product(String name, String... categoryIds) throws Exception {
        return create(productBody(name, categoryIds)).get("id").asString();
    }

    void archive(String id) throws Exception {
        http.perform(asAdmin(post(ADMIN_PRODUCTS + "/" + id + "/archive"))).andExpect(status().isOk());
    }

    JsonNode fetch(String url) throws Exception {
        return read(http.perform(asAdmin(get(url))).andExpect(status().isOk()));
    }

    static List<String> ids(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.get("items").forEach(item -> ids.add(item.get("id").asString()));
        return ids;
    }

    /** Segura um lock no banco até as duas requisições estarem esperando por ele, para que disputem de fato. */
    List<Integer> race(String lockingSql, Callable<Integer> request) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2); Connection gate = dataSource.getConnection()) {
            gate.setAutoCommit(false);
            List<Future<Integer>> futures = new ArrayList<>();
            try (Statement statement = gate.createStatement()) {
                statement.execute(lockingSql);
                futures.add(pool.submit(request));
                futures.add(pool.submit(request));
                long deadline = System.nanoTime() + 10_000_000_000L;
                while (jdbc.sql("SELECT count(*) FROM pg_stat_activity "
                        + "WHERE datname = current_database() AND wait_event_type = 'Lock'")
                        .query(Integer.class).single() < 2) {
                    if (System.nanoTime() > deadline) {
                        throw new AssertionError("As duas requisições não chegaram a esperar o lock");
                    }
                    Thread.sleep(20);
                }
            } finally {
                gate.rollback();
                gate.setAutoCommit(true);
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }
            return statuses.stream().sorted().toList();
        }
    }
}

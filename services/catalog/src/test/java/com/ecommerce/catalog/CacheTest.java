package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.redis.RedisGuard;
import com.ecommerce.platform.test.EventContract;
import com.ecommerce.platform.test.KafkaTestConfiguration;
import com.ecommerce.platform.test.RedisTestConfiguration;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@TestPropertySource(properties = "spring.kafka.listener.auto-startup=true")
@Import({KafkaTestConfiguration.class, RedisTestConfiguration.class, CacheTest.Topics.class})
@Timeout(90)
class CacheTest extends ApiTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Topics {

        @Bean
        NewTopic productTopic() {
            return TopicBuilder.name("catalog.product.v1").partitions(3).build();
        }

        @Bean
        NewTopic stockTopic() {
            return TopicBuilder.name("order.stock.v1").partitions(3).build();
        }
    }

    @Autowired
    CatalogCache cache;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    @Qualifier("redis")
    GenericContainer<?> container;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    KafkaListenerEndpointRegistry listeners;

    @Autowired
    JsonMapper mapper;

    private String id;

    @BeforeEach
    void emptyCache() throws Exception {
        // Receber as partições limpa o cache; que isso não caia no meio de um teste.
        await().until(() -> listeners.getListenerContainers().stream()
                .noneMatch(listener -> listener.getAssignedPartitions().isEmpty()));
        cache.clearIfStale();
        // Depois do teste que pausa o Redis, a conexão ainda pode estar voltando.
        await().ignoreExceptions().until(() -> redis.execute(connection -> {
            connection.serverCommands().flushAll();
            return true;
        }, true));
        id = product("Mouse pad", category("Mesa"));
    }

    @Test
    void aSecondReadAnswersTheSameWithoutTheDatabase() throws Exception {
        for (String url : new String[] {PRODUCTS + "/" + id, PRODUCTS}) {
            JsonNode first = fetch(url);
            int before = SqlCounter.STATEMENTS.get();
            assertThat(fetch(url)).isEqualTo(first);
            assertThat(SqlCounter.STATEMENTS).hasValue(before);
        }
        assertThat(redis.getExpire("catalog:product:" + id, TimeUnit.SECONDS)).isBetween(200L, 330L);
        assertThat(redis.getExpire("catalog:products", TimeUnit.SECONDS)).isBetween(200L, 330L);
    }

    @Test
    void theProductEventReplacesThePageAndTheList() throws Exception {
        fetch(PRODUCTS);
        fetch(PRODUCTS + "/" + id);
        change("20.00");
        assertThat(price()).isEqualTo("10.50");

        kafka.send("catalog.product.v1", id, "{}");

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(price()).isEqualTo("20.00"));
        assertThat(fetch(PRODUCTS).at("/items/0/price").asString()).isEqualTo("20.00");
    }

    @Test
    void receivingThePartitionsClearsWhatNobodyInvalidated() throws Exception {
        fetch(PRODUCTS + "/" + id);
        change("20.00");
        assertThat(price()).isEqualTo("10.50");

        cache.invalidateAll();

        assertThat(price()).isEqualTo("20.00");
    }

    /** A réplica de estoque precisa do histórico; o cache, não. */
    @Test
    void onlyTheCacheListenerSkipsTheHistory() {
        assertThat(listeners.getListenerContainers()).allSatisfy(listener -> assertThat(
                listener.getContainerProperties().getKafkaConsumerProperties().getProperty("auto.offset.reset"))
                .isEqualTo(listener.getContainerProperties().getTopics()[0].equals("catalog.product.v1")
                        ? "latest" : null));
    }

    @Test
    void theStockEventReplacesTheAvailability() throws Exception {
        assertThat(fetch(PRODUCTS + "/" + id).get("available").asBoolean()).isFalse();
        ObjectNode event = (ObjectNode) json.readTree(EventContract.example("stock.availability_changed"));
        event.put("eventId", UUID.randomUUID().toString()).put("aggregateId", id).put("aggregateVersion", 1);
        ((ObjectNode) event.get("data")).put("available", true);

        kafka.send("order.stock.v1", id, json.writeValueAsString(event));

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(fetch(PRODUCTS + "/" + id).get("available").asBoolean()).isTrue());
    }

    @Test
    void archivedAndUnknownProductsStayNotFoundAndLeaveNothingBehind() throws Exception {
        fetch(PRODUCTS + "/" + id);
        archive(id);
        cache.invalidate(id);
        for (String missing : new String[] {id, UUID.randomUUID().toString()}) {
            http.perform(get(PRODUCTS + "/" + missing)).andExpect(status().isNotFound());
            http.perform(get(PRODUCTS + "/" + missing)).andExpect(status().isNotFound());
            assertThat(redis.hasKey("catalog:product:" + missing)).isFalse();
        }
        assertThat(ids(fetch(PRODUCTS + "?category=" + UUID.randomUUID()))).isEmpty();
        assertThat(redis.hasKey("catalog:products")).isFalse();
    }

    @Test
    void aBurstOnAColdProductLoadsItOnceEvenWithTwoInstances() throws Exception {
        CatalogCache other = new CatalogCache(redis, new RedisGuard(), mapper);
        other.clearIfStale();
        ProductResponse product = mapper.convertValue(fetch(PRODUCTS + "/" + id), ProductResponse.class);
        cache.invalidate(id);
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(60)) {
            List<Future<ProductResponse>> answers = new ArrayList<>();
            for (int i = 0; i < 60; i++) {
                CatalogCache instance = i % 2 == 0 ? cache : other;
                answers.add(pool.submit(() -> {
                    start.await();
                    return instance.product(product.id(), () -> {
                        loads.incrementAndGet();
                        pause(100);
                        return product;
                    });
                }));
            }
            start.countDown();
            for (Future<ProductResponse> answer : answers) {
                assertThat(answer.get()).isEqualTo(product);
            }
        }
        assertThat(loads).hasValue(1);
    }

    @Test
    void aValueReadBeforeTheChangeIsNotStoredAfterIt() throws Exception {
        ProductResponse old = mapper.convertValue(fetch(PRODUCTS + "/" + id), ProductResponse.class);
        cache.invalidate(id);

        cache.product(old.id(), () -> {
            cache.invalidate(id);
            return old;
        });

        assertThat(redis.hasKey("catalog:product:" + id)).isFalse();
    }

    @Test
    void aFailedLoadReachesTheCallerAndDoesNotHoldTheNextOne() throws Exception {
        ProductResponse product = mapper.convertValue(fetch(PRODUCTS + "/" + id), ProductResponse.class);
        cache.invalidate(id);
        assertThatThrownBy(() -> cache.product(product.id(), () -> {
            throw new IllegalStateException("database");
        })).hasMessage("database");
        long began = System.nanoTime();
        assertThat(cache.product(product.id(), () -> product)).isEqualTo(product);
        assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofMillis(200));
    }

    @Test
    void anUnreadableEntryIsReplaced() throws Exception {
        redis.opsForHash().put("catalog:product:" + id, "value", "{\"price\": []}");
        assertThat(price()).isEqualTo("10.50");
        assertThat(price()).isEqualTo("10.50");
        assertThat(redis.opsForHash().get("catalog:product:" + id, "value").toString()).contains("Mouse pad");
    }

    /** Pausado, o Redis aceita a conexão e não responde: o pior caso para quem espera. */
    @Test
    void withRedisHangingItAnswersFromTheDatabaseAndNeverServesTheOldPriceAfterwards() throws Exception {
        assertThat(price()).isEqualTo("10.50");
        var docker = container.getDockerClient();
        docker.pauseContainerCmd(container.getContainerId()).exec();
        try {
            assertThat(price()).isEqualTo("10.50");
            change("30.00");
            cache.invalidate(id);
            long began = System.nanoTime();
            for (int i = 0; i < 20; i++) {
                assertThat(price()).isEqualTo("30.00");
            }
            assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofSeconds(2));
        } finally {
            docker.unpauseContainerCmd(container.getContainerId()).exec();
        }
        for (int i = 0; i < 40; i++) {
            assertThat(price()).isEqualTo("30.00");
            pause(100);
        }
        assertThat(redis.hasKey("catalog:product:" + id)).isTrue();
    }

    private String price() throws Exception {
        return fetch(PRODUCTS + "/" + id).get("price").asString();
    }

    private void change(String price) throws Exception {
        JsonNode current = fetch(ADMIN_PRODUCTS + "/" + id);
        Map<String, Object> body = productBody("Mouse pad", current.at("/categories/0/id").asString());
        body.put("price", price);
        body.put("version", current.get("version").asLong());
        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + id), body))).andExpect(status().isOk());
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }
}

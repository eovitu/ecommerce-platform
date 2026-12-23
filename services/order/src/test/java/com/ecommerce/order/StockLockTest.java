package com.ecommerce.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.ecommerce.platform.redis.RedisGuard;
import com.ecommerce.platform.test.RedisTestConfiguration;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;

/** Repete toda a disputa de ConcurrencyTest com a trava ligada e um Redis de verdade. */
@Import(RedisTestConfiguration.class)
class StockLockTest extends ConcurrencyTest {

    @Autowired
    StockLock lock;

    @Autowired
    RedisGuard guard;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    @Qualifier("redis")
    GenericContainer<?> container;

    /** Depois do teste que pausa o Redis, a trava fica desligada por 2 s. */
    @BeforeEach
    void redisIsBack() {
        await().until(() -> guard.call(() -> redis.hasKey("lock:sku:any")).isPresent());
    }

    @Test
    void oneOwnerAtATimeAndNothingLeftBehind() {
        UUID product = UUID.randomUUID();
        AtomicInteger inside = new AtomicInteger();
        List<Boolean> alone = together(IntStream.range(0, 10)
                .<Callable<Boolean>>mapToObj(i -> () -> {
                    try (var held = lock.acquire(List.of(product))) {
                        boolean first = inside.incrementAndGet() == 1;
                        Thread.sleep(10);
                        inside.decrementAndGet();
                        return first;
                    }
                }).toList());

        assertThat(alone).containsOnly(true);
        assertThat(redis.hasKey("lock:sku:" + product)).isFalse();
    }

    @Test
    void aLateOwnerDoesNotReleaseTheLockOfTheNextOne() {
        UUID product = UUID.randomUUID();
        String key = "lock:sku:" + product;
        try (var held = lock.acquire(List.of(product))) {
            assertThat(redis.getExpire(key, TimeUnit.MILLISECONDS)).isBetween(1L, 3000L);
            redis.opsForValue().set(key, "next owner");
        }
        assertThat(redis.opsForValue().get(key)).isEqualTo("next owner");
    }

    /** Uma trava esquecida atrasa a compra em no máximo meio segundo, mesmo com vários produtos presos. */
    @Test
    void aStuckLockOnlyDelaysTheSale() {
        UUID a = product("10.00", 1);
        UUID b = product("10.00", 1);
        redis.opsForValue().set("lock:sku:" + a, "stuck");
        redis.opsForValue().set("lock:sku:" + b, "stuck");
        long began = System.nanoTime();

        Result result = checkout(UUID.randomUUID(), key(), cart(item(a, 1, "10.00"), item(b, 1, "10.00")));

        assertThat(result.status()).isEqualTo(201);
        assertThat(Duration.ofNanos(System.nanoTime() - began))
                .isBetween(StockLock.MAX_WAIT, Duration.ofMillis(1500));
        redis.delete(List.of("lock:sku:" + a, "lock:sku:" + b));
    }

    /** Pausado, o Redis aceita a conexão e não responde. */
    @Test
    void withRedisHangingTheLastUnitIsStillSoldOnce() {
        UUID product = product("10.00", 1);
        String body = cart(item(product, 1, "10.00"));
        var docker = container.getDockerClient();
        docker.pauseContainerCmd(container.getContainerId()).exec();
        try {
            List<Result> results = together(IntStream.range(0, 50)
                    .<Callable<Result>>mapToObj(i -> () ->
                            checkout(UUID.randomUUID(), key(), body)).toList());
            assertThat(results).filteredOn(result -> result.status() == 201).hasSize(1);
            assertThat(results).filteredOn(result -> result.code().equals("OUT_OF_STOCK")).hasSize(49);
        } finally {
            docker.unpauseContainerCmd(container.getContainerId()).exec();
        }
        assertStock(product, 1, 1);
    }
}

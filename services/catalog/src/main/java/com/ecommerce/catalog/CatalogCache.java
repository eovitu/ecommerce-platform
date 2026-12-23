package com.ecommerce.catalog;

import com.ecommerce.platform.redis.RedisGuard;
import com.ecommerce.platform.web.CursorPage;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cache-aside da vitrine. Cada grupo é um hash no Redis e invalidar é apagá-lo.
 *
 * <p>Quem não acha o valor pega uma licença para recarregar, guardada no mesmo hash. A invalidação apaga a
 * licença junto, então um valor lido do banco antes da mudança não consegue ser gravado depois dela.
 */
@Component
class CatalogCache {

    static final String PREFIX = "catalog:";
    static final Duration TTL = Duration.ofMinutes(5);
    private static final Duration LEASE = Duration.ofSeconds(3);
    private static final Duration MAX_WAIT = Duration.ofMillis(300);
    private static final String LISTS = PREFIX + "products";
    private static final String LOAD = "LOAD";
    private static final String WAIT = "WAIT";
    private static final Logger log = LoggerFactory.getLogger(CatalogCache.class);

    /** O TTL do hash acompanha o do campo mais longo: sem ele, o Redis não poderia descartar o hash. */
    private static final String KEEP = """
            local function keep(field, ms)
              redis.call('HPEXPIRE', KEYS[1], ms, 'FIELDS', 1, field)
              redis.call('PEXPIRE', KEYS[1], ms, 'NX')
              redis.call('PEXPIRE', KEYS[1], ms, 'GT')
            end
            """;
    private static final RedisScript<String> READ = RedisScript.of(KEEP + """
            local value = redis.call('HGET', KEYS[1], ARGV[1])
            if value then return value end
            local lease = ARGV[1] .. ':lease'
            if redis.call('HSETNX', KEYS[1], lease, ARGV[2]) == 0 then return 'WAIT' end
            keep(lease, ARGV[3])
            return 'LOAD'
            """, String.class);
    private static final RedisScript<Long> STORE = RedisScript.of(KEEP + """
            local lease = ARGV[1] .. ':lease'
            if redis.call('HGET', KEYS[1], lease) ~= ARGV[2] then return 0 end
            redis.call('HSET', KEYS[1], ARGV[1], ARGV[3])
            keep(ARGV[1], ARGV[4])
            redis.call('HDEL', KEYS[1], lease)
            return 1
            """, Long.class);
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            local lease = ARGV[1] .. ':lease'
            if redis.call('HGET', KEYS[1], lease) ~= ARGV[2] then return 0 end
            return redis.call('HDEL', KEYS[1], lease)
            """, Long.class);

    private final StringRedisTemplate redis;
    private final RedisGuard guard;
    private final JsonMapper json;
    private final Map<String, CompletableFuture<Object>> loading = new ConcurrentHashMap<>();
    // Começa diferente: a instância anterior pode ter caído sem conseguir invalidar algo.
    private final AtomicLong missedInvalidations = new AtomicLong(1);
    private final ReentrantLock clearing = new ReentrantLock();
    private volatile long cleared;

    CatalogCache(StringRedisTemplate redis, RedisGuard guard, JsonMapper json) {
        this.redis = redis;
        this.guard = guard;
        this.json = json;
    }

    ProductResponse product(UUID id, Supplier<ProductResponse> loader) {
        return get(productKey(id.toString()), "value", new TypeReference<>() { }, product -> true, loader);
    }

    /** Página vazia não é guardada: categoria inventada encheria o Redis. */
    CursorPage<ProductResponse> firstPage(UUID category,
            Supplier<CursorPage<ProductResponse>> loader) {
        return get(LISTS, category == null ? "all" : category.toString(), new TypeReference<>() { },
                page -> !page.items().isEmpty(), loader);
    }

    /** Nunca lança nem segura quem chama. Se o Redis não atender, o cache inteiro é apagado quando ele voltar. */
    void invalidate(String productId) {
        if (!guard.run(() -> redis.unlink(List.of(productKey(productId), LISTS)))) {
            missedInvalidations.incrementAndGet();
        }
    }

    /** Vale a partir da próxima leitura, ou em até um segundo. */
    void invalidateAll() {
        missedInvalidations.incrementAndGet();
    }

    @Scheduled(fixedDelay = 1000)
    void clearIfStale() {
        usable();
    }

    private static String productKey(String id) {
        return PREFIX + "product:" + id;
    }

    /** Na mesma instância, pedidos iguais ao mesmo tempo viram uma carga só, com ou sem Redis. */
    @SuppressWarnings("unchecked")
    private <T> T get(String group, String field, TypeReference<T> type, Predicate<T> worthKeeping,
            Supplier<T> loader) {
        String id = group + ' ' + field;
        CompletableFuture<Object> mine = new CompletableFuture<>();
        CompletableFuture<Object> running = loading.putIfAbsent(id, mine);
        if (running != null) {
            try {
                return (T) running.join();
            } catch (CompletionException failure) {
                throw failure.getCause() instanceof RuntimeException cause ? cause : failure;
            }
        }
        try {
            T value = throughRedis(group, field, type, worthKeeping, loader);
            mine.complete(value);
            return value;
        } catch (Throwable failure) {
            mine.completeExceptionally(failure);
            throw failure;
        } finally {
            loading.remove(id, mine);
        }
    }

    private <T> T throughRedis(String group, String field, TypeReference<T> type, Predicate<T> worthKeeping,
            Supplier<T> loader) {
        String token = UUID.randomUUID().toString();
        long deadline = System.nanoTime() + MAX_WAIT.toNanos();
        while (usable()) {
            Optional<String> answer = guard.call(() -> redis.execute(READ, List.of(group), field, token,
                    Long.toString(LEASE.toMillis())));
            if (answer.isEmpty()) {
                break;
            }
            if (answer.get().equals(LOAD)) {
                return load(group, field, token, worthKeeping, loader);
            }
            if (!answer.get().equals(WAIT)) {
                try {
                    return json.readValue(answer.get(), type);
                } catch (JacksonException unreadable) {
                    log.warn("cache_unreadable group={} cause={}", group, unreadable.getMessage());
                    guard.run(() -> redis.unlink(group));
                    break;
                }
            }
            if (System.nanoTime() - deadline >= 0 || !sleep()) {
                break;
            }
        }
        return loader.get();
    }

    private <T> T load(String group, String field, String token, Predicate<T> worthKeeping, Supplier<T> loader) {
        boolean stored = false;
        try {
            T value = loader.get();
            if (worthKeeping.test(value)) {
                String text = json.writeValueAsString(value);
                // A variação evita que tudo o que entrou junto vença junto.
                long ttl = (long) (TTL.toMillis() * ThreadLocalRandom.current().nextDouble(0.9, 1.1));
                stored = guard.run(() -> redis.execute(STORE, List.of(group), field, token, text,
                        Long.toString(ttl)));
            }
            return value;
        } finally {
            if (!stored) {
                guard.run(() -> redis.execute(RELEASE, List.of(group), field, token));
            }
        }
    }

    private boolean usable() {
        if (missedInvalidations.get() == cleared) {
            return true;
        }
        // Enquanto um limpa, os outros leem do banco em vez de esperar.
        if (!clearing.tryLock()) {
            return false;
        }
        try {
            long missed = missedInvalidations.get();
            if (missed != cleared && guard.run(this::clear)) {
                cleared = missed;
            }
            return missed == cleared;
        } finally {
            clearing.unlock();
        }
    }

    private void clear() {
        try (Cursor<String> keys = redis.scan(ScanOptions.scanOptions().match(PREFIX + "*").count(500).build())) {
            keys.forEachRemaining(redis::unlink);
        }
    }

    private static boolean sleep() {
        try {
            Thread.sleep(20);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

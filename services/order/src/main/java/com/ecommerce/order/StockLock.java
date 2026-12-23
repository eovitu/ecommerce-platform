package com.ecommerce.order;

import com.ecommerce.platform.redis.RedisGuard;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Faz quem disputa o mesmo produto esperar aqui, sem segurar conexão do banco. Só alivia: quem não consegue
 * a trava segue assim mesmo, e o UPDATE condicional do PostgreSQL decide a venda.
 */
@Component
public class StockLock {

    static final Duration TTL = Duration.ofSeconds(3);
    static final Duration MAX_WAIT = Duration.ofMillis(500);
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);

    /** Travas obtidas. Fechar solta só as que ainda são desta compra. */
    public final class Held implements AutoCloseable {

        private final String owner = UUID.randomUUID().toString();
        private final List<String> keys = new ArrayList<>();

        @Override
        public void close() {
            for (String key : keys) {
                try {
                    // Por fora da pausa: outra chamada pode ter falhado, e a trava ficaria presa até vencer.
                    redis.execute(RELEASE, List.of(key), owner);
                } catch (DataAccessException away) {
                    guard.failed(away);
                    return;
                }
            }
        }
    }

    private final StringRedisTemplate redis;
    private final RedisGuard guard;
    private final boolean enabled;

    public StockLock(StringRedisTemplate redis, RedisGuard guard, OrderProperties properties) {
        this.redis = redis;
        this.guard = guard;
        this.enabled = properties.lockEnabled();
    }

    /** Os ids precisam vir sempre na mesma ordem. A espera somada não passa de 500 ms. */
    public Held acquire(Iterable<UUID> productIds) {
        Held held = new Held();
        if (!enabled) {
            return held;
        }
        long deadline = System.nanoTime() + MAX_WAIT.toNanos();
        for (UUID id : productIds) {
            String key = "lock:sku:" + id;
            while (true) {
                AtomicBoolean asked = new AtomicBoolean();
                Optional<Boolean> taken = guard.call(() -> {
                    asked.set(true);
                    return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, held.owner, TTL));
                });
                if (taken.isEmpty()) {
                    if (asked.get()) {
                        // O Redis pode ter gravado a trava e só a resposta ter se perdido.
                        held.keys.add(key);
                    }
                    return held;
                }
                if (taken.get()) {
                    held.keys.add(key);
                    break;
                }
                if (System.nanoTime() - deadline >= 0 || !pause()) {
                    return held;
                }
            }
        }
        return held;
    }

    private static boolean pause() {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(3, 12));
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

package com.ecommerce.platform.redis;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;

/**
 * O Redis aqui só alivia, então a falta dele nunca pode virar erro nem espera. Depois de uma falha,
 * ninguém o procura por 2 s, e então uma chamada só confere se ele voltou.
 */
public class RedisGuard {

    static final Duration PAUSE = Duration.ofSeconds(2);
    private static final Logger log = LoggerFactory.getLogger(RedisGuard.class);

    private final LongSupplier nanoTime;
    private final AtomicBoolean down = new AtomicBoolean();
    private final AtomicLong retryAt = new AtomicLong();

    public RedisGuard() {
        this(System::nanoTime);
    }

    RedisGuard(LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    /** Vazio quando o Redis não respondeu ou está em pausa. O fornecedor não pode devolver null. */
    public <T> Optional<T> call(Supplier<T> command) {
        if (!available()) {
            return Optional.empty();
        }
        try {
            T result = command.get();
            succeeded();
            return Optional.of(result);
        } catch (DataAccessException failure) {
            failed(failure);
            return Optional.empty();
        }
    }

    public boolean run(Runnable command) {
        return call(() -> {
            command.run();
            return true;
        }).isPresent();
    }

    /**
     * Com o Redis em falha, só uma chamada por pausa recebe true: todas de uma vez fariam fila atrás da mesma
     * conexão. Quem recebe true precisa usar o Redis e informar o resultado.
     */
    public boolean available() {
        if (!down.get()) {
            return true;
        }
        long now = nanoTime.getAsLong();
        long due = retryAt.get();
        return now - due >= 0 && retryAt.compareAndSet(due, now + PAUSE.toNanos());
    }

    public void succeeded() {
        if (down.get() && down.compareAndSet(true, false)) {
            log.info("redis_back");
        }
    }

    public void failed(Throwable failure) {
        retryAt.set(nanoTime.getAsLong() + PAUSE.toNanos());
        if (down.compareAndSet(false, true)) {
            log.warn("redis_unavailable cause={}", failure.toString());
        }
    }
}

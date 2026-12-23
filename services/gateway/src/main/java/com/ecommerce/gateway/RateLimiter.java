package com.ecommerce.gateway;

import com.ecommerce.platform.redis.RedisGuard;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Token bucket no Redis, somado entre todas as instâncias. O filtro pronto do Spring Cloud Gateway só
 * conta em segundos inteiros, responde 429 sem corpo nem Retry-After e esconde as falhas do Redis.
 *
 * <p>Sem Redis, tudo passa: parar a loja seria pior, e o identity mantém o próprio bloqueio de senha.
 */
@Component
class RateLimiter {

    record Use(String key, EdgeProperties.Limit limit) {
    }

    /** Devolve quantos milissegundos esperar. Só gasta uma ficha se todos os baldes tiverem ao menos uma. */
    private static final RedisScript<Long> TAKE = RedisScript.of("""
            local time = redis.call('TIME')
            local now = time[1] * 1000 + math.floor(time[2] / 1000)
            local wait, tokens = 0, {}
            for i, key in ipairs(KEYS) do
              local burst, every = tonumber(ARGV[2 * i - 1]), tonumber(ARGV[2 * i])
              local saved = redis.call('HMGET', key, 'tokens', 'at')
              tokens[i] = burst
              if saved[1] then
                tokens[i] = math.min(burst, saved[1] + math.max(0, now - saved[2]) / every)
              end
              if tokens[i] < 1 then
                wait = math.max(wait, math.ceil((1 - tokens[i]) * every))
              end
            end
            if wait > 0 then return wait end
            for i, key in ipairs(KEYS) do
              redis.call('HSET', key, 'tokens', tokens[i] - 1, 'at', now)
              redis.call('PEXPIRE', key, ARGV[2 * i - 1] * ARGV[2 * i])
            end
            return 0
            """, Long.class);

    private final ReactiveStringRedisTemplate redis;
    private final RedisGuard guard;
    private final Problems problems;

    RateLimiter(ReactiveStringRedisTemplate redis, RedisGuard guard, Problems problems) {
        this.redis = redis;
        this.guard = guard;
        this.problems = problems;
    }

    /** Deixa seguir ou responde 429. */
    Mono<Void> apply(ServerWebExchange exchange, List<Use> uses, Mono<Void> proceed) {
        return waitMillis(uses).flatMap(wait -> {
            if (wait == 0) {
                return proceed;
            }
            exchange.getResponse().getHeaders()
                    .set(HttpHeaders.RETRY_AFTER, Long.toString(Math.ceilDiv(wait, 1000L)));
            return problems.write(exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Muitas requisições", "Você fez pedidos demais em pouco tempo. Aguarde e tente de novo.");
        });
    }

    private Mono<Long> waitMillis(List<Use> uses) {
        if (!guard.available()) {
            return Mono.just(0L);
        }
        List<String> keys = uses.stream().map(use -> "rate:" + use.key()).toList();
        List<String> args = uses.stream().flatMap(use -> Stream.of(
                Integer.toString(use.limit().burst()), Long.toString(use.limit().every().toMillis()))).toList();
        return Mono.defer(() -> redis.execute(TAKE, keys, args).next())
                // A primeira conexão bloqueia, por isso fora das threads do Netty.
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofMillis(700))
                .doOnNext(answer -> guard.succeeded())
                .onErrorResume(failure -> {
                    guard.failed(failure);
                    return Mono.just(0L);
                })
                // A resposta chega na única thread de rede do Redis, que não pode levar a requisição inteira.
                .publishOn(Schedulers.parallel());
    }
}

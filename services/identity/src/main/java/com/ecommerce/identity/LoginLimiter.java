package com.ecommerce.identity;

import com.ecommerce.platform.web.ApiException;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
class LoginLimiter {

    /**
     * Um endereço para em 10, então sozinho não chega às 50 que bloqueiam a conta. Com o mesmo limite nos
     * dois, bastaria saber o e-mail de alguém para deixá-lo sem entrar.
     */
    static final int MAX_FAILURES_PER_IP = 10;
    static final int MAX_FAILURES_PER_ACCOUNT = 50;

    record Key(String hash, int maxFailures) {
    }

    private final LoginAttemptStore attempts;

    LoginLimiter(LoginAttemptStore attempts) {
        this.attempts = attempts;
    }

    /** Chaves por IP e por conta, sempre ordenadas para que duas requisições travem na mesma ordem. */
    List<Key> keys(String clientIp, String email) {
        return Stream.of(new Key(Sha256.hex("login:ip:" + clientIp), MAX_FAILURES_PER_IP),
                        new Key(Sha256.hex("login:account:" + email), MAX_FAILURES_PER_ACCOUNT))
                .sorted(Comparator.comparing(Key::hash)).toList();
    }

    void rejectIfBlocked(List<Key> keys) {
        Instant now = attempts.now();
        Instant until = latest(keys.stream().map(key -> attempts.blockedUntil(key.hash())), now);
        if (until != null) {
            throw blocked(now, until);
        }
    }

    /** Exige transação: trava as duas chaves, confere o bloqueio e descarta falhas fora da janela. */
    Instant lock(List<Key> keys) {
        keys.forEach(key -> attempts.lock(key.hash()));
        rejectIfBlocked(keys);
        Instant now = attempts.now();
        keys.forEach(key -> attempts.prune(key.hash(), now));
        return now;
    }

    /**
     * Grava a falha e devolve a exceção de bloqueio se ela atingiu um dos limites, senão null. Quem chama só
     * pode lançar depois do commit.
     */
    ApiException recordFailure(List<Key> keys, Instant now) {
        Instant until = latest(keys.stream()
                .map(key -> attempts.recordFailure(key.hash(), key.maxFailures(), now)), now);
        return until == null ? null : blocked(now, until);
    }

    private static Instant latest(Stream<Instant> expiries, Instant now) {
        return expiries.filter(Objects::nonNull).filter(expiry -> expiry.isAfter(now))
                .max(Instant::compareTo).orElse(null);
    }

    private static ApiException blocked(Instant now, Instant until) {
        Duration remaining = Duration.between(now, until);
        long seconds = Math.max(1, remaining.getSeconds() + (remaining.getNano() > 0 ? 1 : 0));
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Muitas tentativas",
                "Muitas tentativas sem sucesso. Tente novamente mais tarde.")
                .withHeader(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
    }
}

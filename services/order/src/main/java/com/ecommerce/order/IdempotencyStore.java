package com.ecommerce.order;

import com.ecommerce.platform.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class IdempotencyStore {

    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_-]{8,128}");

    static final int PURGE_BATCH = 1000;

    public record Stored<T>(int status, T body, boolean replayed) {
    }

    private record Row(String hash, int status, String body) {
    }

    private final JdbcClient db;
    private final JsonMapper json;

    public IdempotencyStore(JdbcClient db, JsonMapper json) {
        this.db = db;
        this.json = json;
    }

    public static void requireKey(String key) {
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED", "Chave de idempotência ausente",
                    "Envie o cabeçalho Idempotency-Key com 8 a 128 letras, números, hífen ou sublinhado.");
        }
    }

    public static String hash(String canonical) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public <T> Optional<Stored<T>> find(UUID user, String operation, String key, String hash, Class<T> type) {
        return db.sql("""
                        SELECT request_hash, status_code, response_body::text AS body FROM idempotency_key
                        WHERE user_id = :user AND operation = :operation AND key = :key
                          AND created_at > now() - interval '24 hours'
                        """)
                .param("user", user).param("operation", operation).param("key", key)
                .query((rs, n) -> new Row(rs.getString("request_hash"), rs.getInt("status_code"), rs.getString("body")))
                .optional()
                .map(row -> {
                    if (!row.hash().equals(hash)) {
                        throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "Chave já utilizada",
                                "Esta Idempotency-Key já foi usada com outro conteúdo.");
                    }
                    return new Stored<>(row.status(), json.readValue(row.body(), type), true);
                });
    }

    /**
     * Deve ser o primeiro comando da transação. Uma duplicata simultânea espera aqui o fim da primeira
     * e recebe a resposta gravada; vazio significa que a chave é desta transação.
     */
    public <T> Optional<Stored<T>> claim(UUID user, String operation, String key, String hash, Class<T> type) {
        db.sql("""
                        DELETE FROM idempotency_key WHERE user_id = :user AND operation = :operation AND key = :key
                          AND created_at <= now() - interval '24 hours'
                        """)
                .param("user", user).param("operation", operation).param("key", key).update();
        int inserted = db.sql("""
                        INSERT INTO idempotency_key (user_id, operation, key, request_hash)
                        VALUES (:user, :operation, :key, :hash) ON CONFLICT DO NOTHING
                        """)
                .param("user", user).param("operation", operation).param("key", key).param("hash", hash).update();
        return inserted == 1 ? Optional.empty() : Optional.of(find(user, operation, key, hash, type).orElseThrow());
    }

    /** Cada lote é uma transação curta; linha presa por uma requisição fica para a próxima rodada. */
    public int purgeExpired() {
        int total = 0;
        int deleted;
        do {
            deleted = db.sql("""
                            DELETE FROM idempotency_key WHERE (user_id, operation, key) IN (
                                SELECT user_id, operation, key FROM idempotency_key
                                WHERE created_at <= now() - interval '24 hours'
                                LIMIT :batch FOR UPDATE SKIP LOCKED)
                            """)
                    .param("batch", PURGE_BATCH).update();
            total += deleted;
        } while (deleted == PURGE_BATCH);
        return total;
    }

    public <T> Stored<T> save(UUID user, String operation, String key, int status, T body) {
        db.sql("""
                        UPDATE idempotency_key SET status_code = :status, response_body = CAST(:body AS jsonb)
                        WHERE user_id = :user AND operation = :operation AND key = :key
                        """)
                .param("status", status).param("body", json.writeValueAsString(body))
                .param("user", user).param("operation", operation).param("key", key).update();
        return new Stored<>(status, body, false);
    }
}

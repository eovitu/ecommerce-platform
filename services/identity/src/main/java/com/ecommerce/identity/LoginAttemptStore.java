package com.ecommerce.identity;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class LoginAttemptStore {

    private final JdbcTemplate jdbc;

    LoginAttemptStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** O upsert trava até o commit mesmo uma chave apagada ou criada ao mesmo tempo. */
    void lock(String key) {
        jdbc.queryForObject("""
                INSERT INTO login_attempt(key_hash) VALUES (?)
                ON CONFLICT (key_hash) DO UPDATE SET key_hash = EXCLUDED.key_hash
                RETURNING key_hash
                """, String.class, key);
    }

    Instant now() {
        return jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
    }

    Instant blockedUntil(String key) {
        var rows = jdbc.query("SELECT blocked_until FROM login_attempt WHERE key_hash = ?",
                LoginAttemptStore::instant, key);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    void prune(String key, Instant now) {
        jdbc.update("""
                UPDATE login_attempt SET failures = ARRAY(
                    SELECT t FROM unnest(failures) t WHERE t > ?::timestamptz - interval '15 minutes'),
                    blocked_until = NULL
                WHERE key_hash = ?
                """, Timestamp.from(now), key);
    }

    /** Devolve o fim do bloqueio quando esta falha atinge o limite, senão null. */
    Instant recordFailure(String key, int maxFailures, Instant now) {
        return jdbc.queryForObject("""
                UPDATE login_attempt SET failures = array_append(failures, ?::timestamptz),
                    blocked_until = CASE WHEN cardinality(failures) + 1 = ?
                        THEN ?::timestamptz + interval '15 minutes' END,
                    retained_until = ?::timestamptz + interval '15 minutes'
                WHERE key_hash = ? RETURNING blocked_until
                """, LoginAttemptStore::instant,
                Timestamp.from(now), maxFailures, Timestamp.from(now), Timestamp.from(now), key);
    }

    /** Linhas travadas são puladas, e a segunda condição não apaga uma falha recém-gravada. */
    int cleanup() {
        return jdbc.update("""
                WITH expired AS (
                    SELECT key_hash FROM login_attempt WHERE retained_until <= clock_timestamp()
                    ORDER BY key_hash LIMIT ? FOR UPDATE SKIP LOCKED
                ) DELETE FROM login_attempt a USING expired e
                WHERE a.key_hash = e.key_hash AND a.retained_until <= clock_timestamp()
                """, ExpiredDataCleanup.BATCH_SIZE);
    }

    private static Instant instant(ResultSet row, int number) throws SQLException {
        Timestamp value = row.getTimestamp(1);
        return value == null ? null : value.toInstant();
    }
}

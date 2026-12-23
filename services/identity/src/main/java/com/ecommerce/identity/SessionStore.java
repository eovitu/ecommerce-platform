package com.ecommerce.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class SessionStore {

    /** Validade absoluta da sessão; a rotação não a estende. */
    static final long LIFETIME_SECONDS = 7 * 24 * 60 * 60;

    record LockedSession(UUID id, UUID userId, boolean usable, long secondsLeft) {
    }

    record TokenState(boolean usable, boolean rotated, boolean reused) {
    }

    private final JdbcClient jdbc;

    SessionStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void create(UUID sessionId, UUID userId) {
        jdbc.sql("""
                INSERT INTO user_session(id, user_id, created_at, expires_at)
                VALUES (?, ?, statement_timestamp(), statement_timestamp() + make_interval(secs => ?))
                """)
                .params(sessionId, userId, LIFETIME_SECONDS)
                .update();
    }

    void addToken(UUID sessionId, String tokenHash) {
        jdbc.sql("""
                INSERT INTO refresh_token(id, session_id, token_hash, created_at, expires_at)
                SELECT ?, id, ?, clock_timestamp(), expires_at FROM user_session WHERE id = ?
                """)
                .params(UUID.randomUUID(), tokenHash, sessionId)
                .update();
    }

    Optional<LockedSession> lockByToken(String tokenHash) {
        return jdbc.sql("""
                SELECT s.id, s.user_id, s.revoked_at IS NULL AND s.expires_at > clock_timestamp() AS usable,
                       ceil(extract(epoch FROM s.expires_at - clock_timestamp()))::bigint AS seconds_left
                FROM user_session s
                WHERE s.id = (SELECT session_id FROM refresh_token WHERE token_hash = ?)
                FOR UPDATE
                """)
                .param(tokenHash)
                .query((row, number) -> new LockedSession(row.getObject("id", UUID.class),
                        row.getObject("user_id", UUID.class), row.getBoolean("usable"), row.getLong("seconds_left")))
                .optional();
    }

    /** Ler só depois de travar a sessão, para enxergar a rotação feita por outra requisição. */
    TokenState tokenState(String tokenHash) {
        return jdbc.sql("""
                SELECT expires_at > clock_timestamp() AS usable, rotated_at IS NOT NULL AS rotated,
                       coalesce(rotated_at < clock_timestamp() - interval '10 seconds', false) AS reused
                FROM refresh_token WHERE token_hash = ?
                """)
                .param(tokenHash)
                .query((row, number) -> new TokenState(
                        row.getBoolean("usable"), row.getBoolean("rotated"), row.getBoolean("reused")))
                .single();
    }

    /**
     * Troca também os irmãos, criados quando duas abas renovam juntas. O cookie só guarda um deles, então
     * o uso posterior de outro indica cópia e revoga a sessão.
     */
    void markRotated(UUID sessionId) {
        jdbc.sql("UPDATE refresh_token SET rotated_at = clock_timestamp() WHERE session_id = ? AND rotated_at IS NULL")
                .param(sessionId)
                .update();
    }

    void revoke(UUID sessionId) {
        jdbc.sql("UPDATE user_session SET revoked_at = clock_timestamp() WHERE id = ? AND revoked_at IS NULL")
                .param(sessionId)
                .update();
    }

    void revokeAll(UUID userId) {
        jdbc.sql("UPDATE user_session SET revoked_at = clock_timestamp() WHERE user_id = ? AND revoked_at IS NULL")
                .param(userId)
                .update();
    }

    /** Os tokens expiram junto com a sessão. Trava as duas linhas e pula as de uma renovação em curso. */
    int deleteExpiredTokens() {
        return jdbc.sql("""
                DELETE FROM refresh_token WHERE id IN (
                    SELECT t.id FROM user_session s JOIN refresh_token t ON t.session_id = s.id
                    WHERE s.expires_at <= clock_timestamp() LIMIT ? FOR UPDATE SKIP LOCKED)
                """)
                .param(ExpiredDataCleanup.BATCH_SIZE)
                .update();
    }

    /** Um token que tenha sobrado sai pelo ON DELETE CASCADE. */
    int deleteExpired() {
        return jdbc.sql("""
                DELETE FROM user_session WHERE id IN (
                    SELECT id FROM user_session WHERE expires_at <= clock_timestamp()
                    LIMIT ? FOR UPDATE SKIP LOCKED)
                """)
                .param(ExpiredDataCleanup.BATCH_SIZE)
                .update();
    }
}

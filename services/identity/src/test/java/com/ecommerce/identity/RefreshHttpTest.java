package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.net.http.HttpResponse;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RefreshHttpTest extends HttpTestBase {

    @Test
    void loginReturnsTheUserAndAHardenedCookie() throws Exception {
        Account account = insertUser();
        var response = login(account.email().toUpperCase(), PASSWORD);

        assertEquals(200, response.statusCode());
        var body = body(response);
        assertEquals("Bearer", body.get("tokenType").asString());
        assertEquals(300, body.get("expiresIn").asInt());
        assertEquals(account.id().toString(), body.get("user").get("id").asString());
        assertEquals(account.email(), body.get("user").get("email").asString());
        assertEquals("USER", body.get("user").get("roles").get(0).asString());
        String cookie = setCookie(response);
        for (String attribute : new String[] {
                "refresh_token=", "HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth", "Max-Age=604800"}) {
            assertTrue(cookie.contains(attribute), cookie);
        }
    }

    @Test
    void onlyTheHashOfTheRefreshTokenIsStored() throws Exception {
        String token = signIn(insertUser()).refreshToken();

        assertEquals(43, token.length());
        assertEquals(0, count("SELECT count(*) FROM refresh_token WHERE token_hash = ?", token));
        assertEquals(1, count("SELECT count(*) FROM refresh_token "
                + "WHERE token_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex')", token));
    }

    @Test
    void refreshRotatesTheTokenInsideTheSameSession() throws Exception {
        Session first = signIn(insertUser());
        Session second = session(refresh(first.refreshToken()));
        Session third = session(refresh(second.refreshToken()));

        assertNotEquals(first.refreshToken(), second.refreshToken());
        assertNotEquals(second.refreshToken(), third.refreshToken());
        assertNotEquals(first.accessToken(), second.accessToken());
        assertEquals(1, count("SELECT count(*) FROM user_session"));
        assertEquals(2, count("SELECT count(*) FROM refresh_token WHERE rotated_at IS NOT NULL"));
        assertEquals(200, me(third.accessToken()).statusCode());
    }

    @Test
    void reuseWithinTheGracePeriodIssuesAnotherToken() throws Exception {
        String first = signIn(insertUser()).refreshToken();
        String second = session(refresh(first)).refreshToken();
        jdbc.update("UPDATE refresh_token SET rotated_at = clock_timestamp() - interval '8 seconds' "
                + "WHERE rotated_at IS NOT NULL");

        String again = session(refresh(first)).refreshToken();

        assertNotEquals(second, again);
        assertEquals(200, refresh(second).statusCode());
        assertEquals(200, refresh(again).statusCode());
    }

    @Test
    void reuseAfterTheGracePeriodRevokesTheWholeSession() throws Exception {
        Account account = insertUser();
        String first = signIn(account).refreshToken();
        String otherDevice = signIn(account).refreshToken();
        String second = session(refresh(first)).refreshToken();
        jdbc.update("UPDATE refresh_token SET rotated_at = clock_timestamp() - interval '11 seconds' "
                + "WHERE rotated_at IS NOT NULL");

        assertInvalidSession(refresh(first));
        assertInvalidSession(refresh(second));
        assertEquals(1, activeSessions(account));
        assertEquals(200, refresh(otherDevice).statusCode());
    }

    /** Quem copiou o token e o usou dentro da tolerância não pode seguir com uma sessão paralela. */
    @Test
    void aSessionCannotGoOnInTwoPlaces() throws Exception {
        String first = signIn(insertUser()).refreshToken();
        String owner = session(refresh(first)).refreshToken();
        String copy = session(refresh(first)).refreshToken();
        String next = session(refresh(owner)).refreshToken();
        jdbc.update("UPDATE refresh_token SET rotated_at = clock_timestamp() - interval '11 seconds' "
                + "WHERE rotated_at IS NOT NULL");

        assertInvalidSession(refresh(copy));
        assertInvalidSession(refresh(next));
    }

    @Test
    void twoSimultaneousRefreshesBothStaySignedIn() throws Exception {
        String token = signIn(insertUser()).refreshToken();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<HttpResponse<String>>[] tabs = transaction().execute(status -> {
                jdbc.queryForList("SELECT id FROM user_session FOR UPDATE");
                @SuppressWarnings("unchecked")
                Future<HttpResponse<String>>[] requests = new Future[] {
                        pool.submit(() -> refresh(token)), pool.submit(() -> refresh(token))};
                // As duas requisições só andam depois que ambas estiverem esperando a mesma linha.
                waitForBlockedBackends(2);
                return requests;
            });
            Session one = session(tabs[0].get(30, TimeUnit.SECONDS));
            Session two = session(tabs[1].get(30, TimeUnit.SECONDS));

            assertNotEquals(one.refreshToken(), two.refreshToken());
            assertEquals(200, refresh(one.refreshToken()).statusCode());
            assertEquals(200, refresh(two.refreshToken()).statusCode());
        }
        assertEquals(1, count("SELECT count(*) FROM user_session WHERE revoked_at IS NULL"));
    }

    @Test
    void missingOrUnknownTokenClearsTheCookie() throws Exception {
        assertInvalidSession(send("POST", "/api/v1/auth/refresh", null));
        assertInvalidSession(refresh("unknown"));
    }

    @Test
    void sessionExpiresAbsolutelyEvenWhenRotating() throws Exception {
        String token = signIn(insertUser()).refreshToken();
        jdbc.update("UPDATE user_session SET expires_at = clock_timestamp() + interval '1 hour'");

        var response = refresh(token);
        String next = session(response).refreshToken();

        assertTrue(setCookie(response).contains("Max-Age=3600"), setCookie(response));
        jdbc.update("UPDATE user_session SET expires_at = clock_timestamp() - interval '1 second'");
        assertInvalidSession(refresh(next));
    }

    @Test
    void inactiveUserCannotLogInOrRefresh() throws Exception {
        Account account = insertUser();
        String token = signIn(account).refreshToken();
        jdbc.update("UPDATE users SET active = false WHERE id = ?", account.id());

        var login = login(account.email(), PASSWORD);
        assertEquals(401, login.statusCode());
        assertEquals("INVALID_CREDENTIALS", code(login));
        assertInvalidSession(refresh(token));
    }

    @Test
    void cleanupRemovesOnlyExpiredSessionsAndTheirTokens() throws Exception {
        signIn(insertUser());
        jdbc.update("UPDATE user_session SET expires_at = clock_timestamp() - interval '1 second'");
        String alive = signIn(insertUser()).refreshToken();

        cleanup.run();

        assertEquals(1, count("SELECT count(*) FROM user_session"));
        assertEquals(1, count("SELECT count(*) FROM refresh_token"));
        assertEquals(200, refresh(alive).statusCode());
    }

    @Test
    void cleanupClearsABacklogLargerThanOneBatch() throws Exception {
        Account account = insertUser();
        String alive = signIn(account).refreshToken();
        jdbc.update("INSERT INTO login_attempt(key_hash, retained_until) "
                + "SELECT 'expired-' || n, clock_timestamp() - interval '1 second' FROM generate_series(1, 1201) n");
        jdbc.update("INSERT INTO user_session(id, user_id, created_at, expires_at) "
                + "SELECT gen_random_uuid(), ?, now() - interval '8 days', now() - interval '1 day' "
                + "FROM generate_series(1, 501)", account.id());
        jdbc.update("INSERT INTO refresh_token(id, session_id, token_hash, created_at, expires_at) "
                + "SELECT gen_random_uuid(), s.id, s.id || '-' || n, s.created_at, s.expires_at "
                + "FROM user_session s, generate_series(1, 2) n WHERE s.expires_at < now()");

        cleanup.run();

        assertEquals(0, count("SELECT count(*) FROM login_attempt WHERE key_hash LIKE 'expired-%'"));
        assertEquals(1, count("SELECT count(*) FROM user_session"));
        assertEquals(1, count("SELECT count(*) FROM refresh_token"));
        assertEquals(200, refresh(alive).statusCode());
        // 1201 tentativas, 1002 tokens e 501 sessões, no máximo 500 por chamada.
        verify(attemptStore, times(3)).cleanup();
        verify(sessionStore, times(3)).deleteExpiredTokens();
        verify(sessionStore, times(2)).deleteExpired();
    }

    @org.springframework.beans.factory.annotation.Autowired
    ExpiredDataCleanup cleanup;

    private void assertInvalidSession(HttpResponse<String> response) {
        assertEquals(401, response.statusCode(), response.body());
        assertEquals("INVALID_SESSION", code(response));
        assertTrue(setCookie(response).startsWith("refresh_token=;"), setCookie(response));
        assertTrue(setCookie(response).contains("Max-Age=0"), setCookie(response));
    }

    private void waitForBlockedBackends(int expected) {
        try (var observer = Executors.newSingleThreadExecutor()) {
            // Outra conexão, porque pg_stat_activity é congelada dentro de uma transação.
            observer.submit(() -> {
                await(() -> count("SELECT count(*) FROM pg_stat_activity "
                        + "WHERE datname = current_database() AND wait_event_type = 'Lock'") >= expected);
                return null;
            }).get(30, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}

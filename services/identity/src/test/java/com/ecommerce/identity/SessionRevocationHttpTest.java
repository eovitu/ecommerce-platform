package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.ecommerce.platform.test.TestTokens;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class SessionRevocationHttpTest extends HttpTestBase {

    @Test
    void logoutRevokesEverySessionAndRequiresAuthentication() throws Exception {
        Account account = insertUser();
        Session first = signIn(account);
        Session second = signIn(account);
        Session stranger = signIn(insertUser());

        assertEquals(401, send("POST", "/api/v1/auth/logout", null).statusCode());
        var logout = logout(first);

        assertEquals(204, logout.statusCode());
        assertTrue(setCookie(logout).contains("Max-Age=0"), setCookie(logout));
        assertEquals(401, refresh(first.refreshToken()).statusCode());
        assertEquals(401, refresh(second.refreshToken()).statusCode());
        assertEquals(200, refresh(stranger.refreshToken()).statusCode());
    }

    @Test
    void passwordChangeRevokesEverySession() throws Exception {
        Account account = insertUser();
        Session first = signIn(account);
        Session second = signIn(account);

        assertEquals(204, changePassword(first, PASSWORD, NEW_PASSWORD).statusCode());

        assertEquals(401, refresh(first.refreshToken()).statusCode());
        assertEquals(401, refresh(second.refreshToken()).statusCode());
        assertEquals(401, login(account.email(), PASSWORD).statusCode());
        assertEquals(200, login(account.email(), NEW_PASSWORD).statusCode());
    }

    @Test
    void logoutAllowsAFreshLogin() throws Exception {
        Account account = insertUser();
        assertEquals(204, logout(signIn(account)).statusCode());
        assertEquals(200, refresh(signIn(account).refreshToken()).statusCode());
    }

    @Test
    void failedPasswordChangeRollsBackPasswordAndSessions() throws Exception {
        Account account = insertUser();
        Session session = signIn(account);
        doThrow(new DataAccessResourceFailureException("private")).when(sessionStore).revokeAll(any());

        assertEquals(503, changePassword(session, PASSWORD, NEW_PASSWORD).statusCode());

        assertEquals(200, login(account.email(), PASSWORD).statusCode());
        assertEquals(200, refresh(session.refreshToken()).statusCode());
    }

    @Test
    void wrongCurrentPasswordIsRejectedAndCounted() throws Exception {
        Account account = insertUser();
        Session session = signIn(account);

        var response = changePassword(session, "Errada@123", NEW_PASSWORD);

        assertEquals(422, response.statusCode());
        assertEquals("WRONG_PASSWORD", code(response));
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE cardinality(failures) = 1"));
        assertEquals(200, refresh(session.refreshToken()).statusCode());
    }

    @Test
    void passwordGuessingThroughPasswordChangeIsLimited() throws Exception {
        Account account = insertUser();
        Session session = signIn(account);
        for (int i = 0; i < 9; i++) {
            assertEquals(422, changePassword(session, "Palpite@" + i, NEW_PASSWORD).statusCode());
        }
        assertEquals(429, changePassword(session, "Palpite@9", NEW_PASSWORD).statusCode());
        var blocked = changePassword(session, PASSWORD, NEW_PASSWORD);
        assertEquals(429, blocked.statusCode());
        assertTrue(blocked.headers().firstValue("Retry-After").isPresent());
        assertEquals(429, login(account.email(), PASSWORD).statusCode());
    }

    @Test
    void refreshReadsTheCurrentRoleAndName() throws Exception {
        Account account = insertUser();
        Session session = signIn(account);
        jdbc.update("UPDATE users SET role = 'ADMIN', name = 'Outro Nome' WHERE id = ?", account.id());

        var body = body(refresh(session.refreshToken()));

        assertEquals("ADMIN", body.get("user").get("roles").get(0).asString());
        assertEquals("Outro Nome", body.get("user").get("name").asString());
    }

    @Test
    void foreignExpiredAndMalformedTokensAre401() throws Exception {
        Account account = insertUser();
        String valid = signIn(account).accessToken();
        for (String token : List.of(TestTokens.user(account.id()), TestTokens.expired(account.id()),
                TestTokens.foreignKey(account.id()), "invalid", valid + "x")) {
            var response = me(token);
            assertEquals(401, response.statusCode(), token);
            assertEquals("UNAUTHORIZED", code(response));
        }
    }

    @Test
    void databaseFailureIsGeneric503() throws Exception {
        Account account = insertUser();
        String token = signIn(account).accessToken();
        jdbc.execute("ALTER TABLE users RENAME TO unavailable_users");
        try {
            var response = me(token);
            assertEquals(503, response.statusCode());
            assertFalse(response.body().contains(account.email()));
            assertFalse(response.body().contains("users"));
            assertEquals(503, login(account.email(), PASSWORD).statusCode());
        } finally {
            jdbc.execute("ALTER TABLE unavailable_users RENAME TO users");
        }
    }

    @Test
    void concurrentLogoutsPasswordChangeAndLoginsLeaveNoSessionBehind() throws Exception {
        Account account = insertUser();
        Session before = signIn(account);
        int requests = 8;
        var ready = new CountDownLatch(requests);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                int n = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    if (n == 1) {
                        return changePassword(before, PASSWORD, NEW_PASSWORD).statusCode();
                    }
                    return n % 2 == 0 ? logout(before).statusCode() : login(account.email(), PASSWORD).statusCode();
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (var future : futures) {
                int status = future.get(30, TimeUnit.SECONDS);
                assertTrue(status == 200 || status == 204 || status == 401, "HTTP " + status);
            }
        }
        // Todo login com a senha antiga ou foi revogado ou foi recusado.
        assertEquals(0, activeSessions(account));
        assertEquals(200, login(account.email(), NEW_PASSWORD).statusCode());
    }

    @Test
    void passwordChangedWhileBcryptRunsInvalidatesTheLogin() throws Exception {
        Account account = insertUser();
        String otherHash = "$2a$10$" + "a".repeat(53);
        org.mockito.Mockito.doAnswer(invocation -> {
            Object matches = invocation.callRealMethod();
            jdbc.update("UPDATE users SET password_hash = ? WHERE id = ?", otherHash, account.id());
            return matches;
        }).when(encoder).matches(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());

        assertEquals(401, login(account.email(), PASSWORD).statusCode());
        assertEquals(0, activeSessions(account));
    }

    private HttpResponse<String> logout(Session session) throws Exception {
        return send("POST", "/api/v1/auth/logout", null, "Authorization", bearer(session.accessToken()));
    }

    private HttpResponse<String> changePassword(Session session, String current, String next) throws Exception {
        return send("PUT", "/api/v1/users/me/password", passwordChange(current, next),
                "Authorization", bearer(session.accessToken()));
    }
}

package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;

class LoginRateLimitHttpTest extends HttpTestBase {

    private static final String WRONG = "Wrong@123";

    @Autowired
    AuthService auth;

    @Test
    void tenthFailureFromOneIpBlocksItAndCommitsBothCountersBeforeHttpError() throws Exception {
        for (int i = 1; i <= 9; i++) {
            var response = login("absent@example.com", WRONG);
            assertEquals(401, response.statusCode());
            assertEquals("INVALID_CREDENTIALS", code(response));
        }
        var blocked = login("absent@example.com", WRONG);
        assertEquals(429, blocked.statusCode());
        assertEquals("TOO_MANY_ATTEMPTS", code(blocked));
        assertEquals("900", blocked.headers().firstValue("Retry-After").orElseThrow());
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE cardinality(failures) = 10"));
        assertEquals(1, count("SELECT count(*) FROM login_attempt WHERE blocked_until IS NOT NULL"));
    }

    /** Quem só sabe o e-mail para no próprio bloqueio, e o dono continua entrando de outro lugar. */
    @Test
    void oneAttackerCannotLockSomebodyElseOut() {
        Account account = insertUser();
        for (int i = 0; i < 9; i++) {
            invalid(account.email(), "attacker");
        }
        for (int i = 0; i < 60; i++) {
            assertBlocked(account.email(), "attacker");
        }
        auth.login(new LoginRequest(account.email(), PASSWORD), "home");
    }

    @Test
    void correctPasswordCannotBypassBlockAndBlockedAttemptsDoNotExtendIt() throws Exception {
        Account account = insertUser();
        for (int i = 0; i < 10; i++) {
            login(account.email(), WRONG);
        }
        var before = jdbc.queryForList("SELECT blocked_until, failures::text FROM login_attempt ORDER BY key_hash");
        assertEquals(429, login(account.email(), PASSWORD).statusCode());
        assertEquals(before,
                jdbc.queryForList("SELECT blocked_until, failures::text FROM login_attempt ORDER BY key_hash"));
    }

    @Test
    void successfulLoginDoesNotResetFailures() throws Exception {
        Account account = insertUser();
        for (int i = 0; i < 8; i++) {
            assertEquals(401, login(account.email(), WRONG).statusCode());
        }
        assertEquals(200, login(account.email(), PASSWORD).statusCode());
        assertEquals(401, login(account.email(), WRONG).statusCode());
        assertEquals(429, login(account.email(), WRONG).statusCode());
    }

    @Test
    void fiftyFailuresFromDifferentIpsBlockTheAccount() {
        for (int i = 0; i < 49; i++) {
            invalid("shared@example.com", "ip-" + i);
        }
        assertBlocked("shared@example.com", "another-ip");
    }

    @Test
    void ipCounterIsSharedBetweenDifferentAccounts() {
        for (int i = 0; i < 9; i++) {
            invalid("account" + i + "@example.com", "shared-ip");
        }
        assertBlocked("last@example.com", "shared-ip");
    }

    @Test
    void emailCaseAndSpacesShareTheSameAccountCounter() {
        for (int i = 0; i < 49; i++) {
            invalid(i % 2 == 0 ? "  Case@Example.com " : "case@example.com", "ip-" + i);
        }
        assertBlocked("CASE@EXAMPLE.COM", "another-ip");
    }

    @Test
    void forgedForwardingAndClientIpHeadersCannotChangeRemoteIp() throws Exception {
        for (int i = 0; i < 9; i++) {
            assertEquals(401, login("spoof" + i + "@example.com", WRONG,
                    "X-Forwarded-For", "203.0.113." + i, "Forwarded", "for=203.0.113." + i,
                    "X-Client-Ip", "203.0.113." + i).statusCode());
        }
        assertEquals(429, login("spoof-last@example.com", WRONG, "X-Client-Ip", "198.51.100.1").statusCode());
        assertEquals(11, count("SELECT count(*) FROM login_attempt"));
    }

    @Test
    void counterCommitsDespiteOuterRollback() {
        assertThrows(IllegalStateException.class, () -> transaction().execute(status -> {
            invalid("rollback@example.com", "origin");
            throw new IllegalStateException("outer rollback");
        }));
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE cardinality(failures) = 1"));
        for (int i = 0; i < 8; i++) {
            invalid("rollback@example.com", "origin");
        }
        assertEquals(900, assertBlocked("rollback@example.com", "origin"));
    }

    @Test
    void exactSlidingWindowDropsBoundaryAndRetainsNewerFailure() {
        invalid("window@example.com", "origin");
        Instant now = Instant.parse("2030-01-01T12:00:00Z");
        jdbc.update("UPDATE login_attempt SET failures = ARRAY[?::timestamptz, ?::timestamptz]",
                Timestamp.from(now.minusSeconds(900)), Timestamp.from(now.minusSeconds(899)));
        doReturn(now).when(attemptStore).now();
        invalid("window@example.com", "origin");
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE cardinality(failures) = 2"));
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE failures[1] = ?::timestamptz",
                Timestamp.from(now.minusSeconds(899))));
    }

    @Test
    void blockExpiresExactlyAndRetryAfterRoundsUpLargestExpiry() throws Exception {
        Account account = insertUser();
        login(account.email(), WRONG);
        Instant now = Instant.parse("2030-01-01T12:00:00Z");
        doReturn(now).when(attemptStore).now();
        jdbc.update("UPDATE login_attempt SET blocked_until = ?::timestamptz, retained_until = ?::timestamptz",
                Timestamp.from(now.plusMillis(1001)), Timestamp.from(now.plusSeconds(2)));
        String one = jdbc.queryForObject("SELECT min(key_hash) FROM login_attempt", String.class);
        jdbc.update("UPDATE login_attempt SET blocked_until = ?::timestamptz WHERE key_hash = ?",
                Timestamp.from(now.plusMillis(2001)), one);
        var blocked = login(account.email(), PASSWORD);
        assertEquals(429, blocked.statusCode());
        assertEquals("3", blocked.headers().firstValue("Retry-After").orElseThrow());
        jdbc.update("UPDATE login_attempt SET blocked_until = ?::timestamptz, failures = ARRAY[?::timestamptz]",
                Timestamp.from(now), Timestamp.from(now.minusSeconds(900)));
        assertEquals(200, login(account.email(), PASSWORD).statusCode());
        assertEquals(2, count("SELECT count(*) FROM login_attempt "
                + "WHERE cardinality(failures) = 0 AND blocked_until IS NULL"));
    }

    @Test
    void concurrentRequestsRecordExactlyTenFailuresAndNeverOverrun() throws Exception {
        // Todas passam pela primeira checagem antes de qualquer falha ser gravada.
        var insideBcrypt = new CyclicBarrier(16);
        doAnswer(invocation -> {
            insideBcrypt.await(20, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(encoder).matches(anyString(), anyString());
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                futures.add(pool.submit(() -> login("concurrent@example.com", WRONG).statusCode()));
            }
            int unauthorized = 0;
            int blocked = 0;
            for (var future : futures) {
                int status = future.get(30, TimeUnit.SECONDS);
                if (status == 401) {
                    unauthorized++;
                } else if (status == 429) {
                    blocked++;
                } else {
                    fail("HTTP " + status);
                }
            }
            assertEquals(9, unauthorized);
            assertEquals(7, blocked);
        }
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE cardinality(failures) = 10"));
    }

    @Test
    void cleanupSkipsLockedKeyAndDoesNotLoseFreshConcurrentFailure() throws Exception {
        invalid("cleanup@example.com", "origin");
        jdbc.update("UPDATE login_attempt SET retained_until = clock_timestamp() - interval '1 second'");
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = pool.submit(() -> transaction().execute(status -> {
                List<String> keys = jdbc.queryForList(
                        "SELECT key_hash FROM login_attempt ORDER BY key_hash FOR UPDATE", String.class);
                locked.countDown();
                awaitLatch(release);
                keys.forEach(key -> attemptStore.recordFailure(key, 10, attemptStore.now()));
                return null;
            }));
            assertTrue(locked.await(10, TimeUnit.SECONDS));
            attemptStore.cleanup();
            assertEquals(2, count("SELECT count(*) FROM login_attempt"));
            release.countDown();
            pending.get(20, TimeUnit.SECONDS);
        }
        attemptStore.cleanup();
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE cardinality(failures) = 2"));
        jdbc.update("UPDATE login_attempt SET retained_until = clock_timestamp() - interval '1 second'");
        attemptStore.cleanup();
        assertEquals(0, count("SELECT count(*) FROM login_attempt"));
        invalid("cleanup@example.com", "origin");
        assertEquals(2, count("SELECT count(*) FROM login_attempt WHERE cardinality(failures) = 1"));
    }

    @Test
    void invalidBodyIsAValidationErrorWithoutCounting() throws Exception {
        assertEquals(422, login("invalid-email", WRONG).statusCode());
        assertEquals(400, send("POST", "/api/v1/auth/login", "{").statusCode());
        assertEquals(0, count("SELECT count(*) FROM login_attempt"));
    }

    @Test
    void persistenceFailureReturnsGeneric503() throws Exception {
        doThrow(new DataAccessResourceFailureException("private database detail"))
                .when(attemptStore).lock(anyString());
        HttpResponse<String> response = login("unavailable@example.com", WRONG);
        assertEquals(503, response.statusCode());
        assertFalse(response.body().contains("private database detail"));
    }

    @Test
    void missingLimiterStorageFailsClosedEvenWithValidCredentials() throws Exception {
        Account account = insertUser();
        jdbc.execute("ALTER TABLE login_attempt RENAME TO login_attempt_unavailable");
        try {
            var response = login(account.email(), PASSWORD);
            assertEquals(503, response.statusCode());
            assertFalse(response.body().contains("login_attempt"));
            assertFalse(response.body().contains(account.email()));
            assertFalse(response.body().toLowerCase().contains("token"));
        } finally {
            jdbc.execute("ALTER TABLE login_attempt_unavailable RENAME TO login_attempt");
        }
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private com.ecommerce.platform.web.ApiException attempt(String email, String ip) {
        return assertThrows(com.ecommerce.platform.web.ApiException.class,
                () -> auth.login(new LoginRequest(email, WRONG), ip));
    }

    private void invalid(String email, String ip) {
        assertEquals("INVALID_CREDENTIALS", attempt(email, ip).code());
    }

    private long assertBlocked(String email, String ip) {
        var blocked = attempt(email, ip);
        assertEquals("TOO_MANY_ATTEMPTS", blocked.code());
        return Long.parseLong(blocked.headers().getFirst("Retry-After"));
    }
}

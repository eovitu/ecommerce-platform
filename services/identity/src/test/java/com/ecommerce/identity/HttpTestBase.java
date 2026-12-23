package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ecommerce.platform.test.PostgresTestConfiguration;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "identity.password.max-concurrent=16",
        "identity.cleanup.initial-delay=PT1H"
})
@Import(PostgresTestConfiguration.class)
abstract class HttpTestBase {

    static final String PASSWORD = "Senha@123";
    static final String NEW_PASSWORD = "NovaSenha@456";
    private static final String PASSWORD_HASH = new BCryptPasswordEncoder().encode(PASSWORD);
    private static final Path KEY_FILE = generateKey();
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry registry) {
        registry.add("identity.signing.private-key-path", KEY_FILE::toString);
    }

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    PlatformTransactionManager transactionManager;
    @MockitoSpyBean
    PasswordEncoder encoder;
    @MockitoSpyBean
    LoginAttemptStore attemptStore;
    @MockitoSpyBean
    SessionStore sessionStore;
    @LocalServerPort
    int port;

    @BeforeEach
    void cleanDatabase() {
        jdbc.update("DELETE FROM login_attempt");
        jdbc.update("DELETE FROM users");
    }

    private static Path generateKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            Path file = Files.createTempFile("identity-test", ".pem");
            file.toFile().deleteOnExit();
            Files.writeString(file, "-----BEGIN PRIVATE KEY-----\n"
                    + Base64.getMimeEncoder().encodeToString(pair.getPrivate().getEncoded())
                    + "\n-----END PRIVATE KEY-----\n");
            return file;
        } catch (NoSuchAlgorithmException | IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    record Account(UUID id, String email) {
    }

    record Session(String accessToken, String refreshToken) {
    }

    Account insertUser() {
        return insertUser("USER");
    }

    Account insertUser(String role) {
        UUID id = UUID.randomUUID();
        String email = id + "@example.com";
        jdbc.update("INSERT INTO users(id, name, email, password_hash, role) VALUES (?, 'Cliente Teste', ?, ?, ?)",
                id, email, PASSWORD_HASH, role);
        return new Account(id, email);
    }

    HttpResponse<String> send(String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    static String bearer(String token) {
        return "Bearer " + token;
    }

    static String credentials(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    static String passwordChange(String current, String next) {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
    }

    HttpResponse<String> login(String email, String password, String... headers) throws Exception {
        return send("POST", "/api/v1/auth/login", credentials(email, password), headers);
    }

    Session signIn(Account account) throws Exception {
        return session(login(account.email(), PASSWORD));
    }

    Session session(HttpResponse<String> response) {
        assertEquals(200, response.statusCode(), response.body());
        return new Session(body(response).get("accessToken").asString(), refreshCookie(response));
    }

    static String setCookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElse("");
    }

    static String refreshCookie(HttpResponse<String> response) {
        String cookie = setCookie(response);
        return cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'));
    }

    HttpResponse<String> refresh(String refreshToken) throws Exception {
        return send("POST", "/api/v1/auth/refresh", null, "Cookie", "refresh_token=" + refreshToken);
    }

    HttpResponse<String> me(String accessToken) throws Exception {
        return send("GET", "/api/v1/users/me", null, "Authorization", bearer(accessToken));
    }

    JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    String code(HttpResponse<String> response) {
        return body(response).get("code").asString();
    }

    int count(String sql, Object... arguments) {
        return jdbc.queryForObject(sql, Integer.class, arguments);
    }

    int activeSessions(Account account) {
        return count("SELECT count(*) FROM user_session WHERE user_id = ? AND revoked_at IS NULL", account.id());
    }

    TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.call()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Condição não atingida");
            }
            Thread.onSpinWait();
        }
    }
}

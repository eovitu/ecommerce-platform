package com.ecommerce.gateway;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Gateway de verdade numa porta, com identity, catalog, order e search falsos atrás dele. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "platform.jwt.issuer=" + Tokens.ISSUER,
        "platform.jwt.audience=" + Tokens.AUDIENCE,
        "spring.cloud.gateway.server.webflux.httpclient.response-timeout=1500ms",
        "gateway.breaker.open-duration=1s",
        "gateway.health.interval=1h",
        // Sem Redis: estes testes também provam que o gateway funciona sem ele.
        "spring.data.redis.port=1"
})
abstract class GatewayHttpTest {

    static final StubService IDENTITY = new StubService();
    static final StubService CATALOG = new StubService();
    static final StubService ORDER = new StubService();
    static final StubService SEARCH = new StubService();
    static final StubService JWKS = new StubService();

    static {
        JWKS.behaviour = hit -> new StubService.Reply(200, Tokens.jwks(), java.util.List.of(), 0);
    }

    static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @LocalServerPort
    int port;

    @LocalManagementPort
    int managementPort;

    @Autowired
    Backends backends;

    @Autowired
    PlatformReports reports;

    @DynamicPropertySource
    static void stubs(DynamicPropertyRegistry registry) {
        registry.add("gateway.services.identity-url", IDENTITY::url);
        registry.add("gateway.services.catalog-url", CATALOG::url);
        registry.add("gateway.services.order-url", ORDER::url);
        registry.add("gateway.services.search-url", SEARCH::url);
        registry.add("platform.jwt.jwk-set-uri", () -> JWKS.url() + "/jwks");
    }

    @BeforeEach
    void clean() {
        IDENTITY.reset();
        CATALOG.reset();
        ORDER.reset();
        SEARCH.reset();
        backends.reset();
        reports.clear();
    }

    HttpResponse<String> send(String method, String path, String body, String... headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20))
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        try {
            return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    HttpResponse<String> get(String path, String... headers) {
        return send("GET", path, null, headers);
    }

    static String[] bearer(String token) {
        return new String[] {"Authorization", "Bearer " + token};
    }

    /** Escreve a linha da requisição como veio, sem o cliente normalizar o caminho. */
    int rawStatus(int toPort, String method, String target, String token) {
        try (Socket socket = new Socket("127.0.0.1", toPort)) {
            socket.setSoTimeout(10_000);
            String authorization = token == null ? "" : "Authorization: Bearer " + token + "\r\n";
            socket.getOutputStream().write((method + " " + target + " HTTP/1.1\r\nHost: localhost\r\n"
                    + authorization + "Content-Length: 0\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
            return Integer.parseInt(response.substring(9, 12));
        } catch (IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }
}

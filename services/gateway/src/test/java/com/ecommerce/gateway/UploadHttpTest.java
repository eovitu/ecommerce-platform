package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"gateway.body.timeout=500ms", "gateway.body.upload-timeout=2s",
        "spring.cloud.gateway.server.webflux.httpclient.response-timeout=1s",
        "gateway.body.upload-response-timeout=4s"})
class UploadHttpTest extends GatewayHttpTest {

    private static final String UPLOAD = "/api/v1/admin/products/0b0f4c5e/images";
    private static final int LIMIT = 6 * 1024 * 1024;

    @Test
    void anAdminSendsUpToSixMegabytes() {
        var response = send("POST", UPLOAD, "a".repeat(LIMIT), bearer(Tokens.admin()));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(CATALOG.hits.getFirst().body()).hasSize(LIMIT);
    }

    @Test
    void overSixMegabytesIsRefused() throws Exception {
        assertThat(headersOnly("POST", UPLOAD, Tokens.admin(), LIMIT + 1)).isEqualTo(413);
        assertThat(CATALOG.hits).isEmpty();
    }

    /** A resposta sai sem o corpo ter sido enviado: o token é conferido antes de receber. */
    @ParameterizedTest
    @ValueSource(strings = {UPLOAD, "/api/v1/%61dmin/products/0b0f4c5e/images",
            "/api/v1/admin/products/0b0f4c5e/%69mages", "/api/v1/admin/%70roducts/0b0f4c5e/images"})
    void onlyAnAdminTokenGetsTheBodyReceived(String path) throws Exception {
        assertThat(headersOnly("POST", path, null, LIMIT)).isEqualTo(401);
        assertThat(headersOnly("POST", path, Tokens.user(), LIMIT)).isEqualTo(403);
        assertThat(headersOnly("POST", path, Tokens.expired(), LIMIT)).isEqualTo(401);
        assertThat(headersOnly("POST", path, Tokens.foreignKey(), LIMIT)).isEqualTo(401);
        assertThat(CATALOG.hits).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "PUT, /api/v1/admin/products/1/images",
            "POST, /api/v1/admin/products/1/images/",
            "POST, /api/v1/admin/products/1/images/2",
            "POST, /api/v1/admin/products//images",
            "POST, /api/v1/admin/products/images",
            "POST, /api/v1/admin/products",
            "POST, /api/v1/admin/categories/1/images",
            "POST, /api/v1/admin/products/1%2Fx/images"})
    void everyOtherRouteKeepsTheSmallLimit(String method, String path) throws Exception {
        assertThat(headersOnly(method, path, Tokens.admin(), 64 * 1024 + 1)).isIn(404, 413);
        assertThat(CATALOG.hits).isEmpty();
    }

    /** O catalog processa a imagem antes de responder: um 504 aqui faria o admin enviar de novo. */
    @Test
    void theUploadWaitsLongerForTheAnswerThanTheOtherRoutes() {
        CATALOG.behaviour = hit -> StubService.Reply.of(201).after(2000);

        assertThat(send("POST", UPLOAD, "abc", bearer(Tokens.admin())).statusCode()).isEqualTo(201);
        assertThat(send("POST", "/api/v1/admin/products", "{}", bearer(Tokens.admin())).statusCode())
                .isEqualTo(504);

        CATALOG.behaviour = hit -> StubService.Reply.of(201).after(5000);
        assertThat(send("POST", UPLOAD, "abc", bearer(Tokens.admin())).statusCode()).isEqualTo(504);
    }

    @Test
    void theUploadHasItsOwnDeadline() throws Exception {
        try (Socket socket = open("POST", UPLOAD, Tokens.admin(), 4)) {
            Thread.sleep(1000);
            socket.getOutputStream().write("abcd".getBytes(StandardCharsets.ISO_8859_1));
            assertThat(status(socket)).isEqualTo(200);
        }
        try (Socket socket = open("POST", UPLOAD, Tokens.admin(), 4)) {
            assertThat(status(socket)).isEqualTo(408);
        }
        assertThat(CATALOG.hits).hasSize(1);
    }

    @Test
    void atMostFourAtTheSameTime() {
        CATALOG.behaviour = hit -> StubService.Reply.of(200).after(1500);
        List<CompletableFuture<HttpResponse<String>>> running =
                IntStream.range(0, 4).mapToObj(i -> upload()).toList();
        await().atMost(Duration.ofSeconds(10)).until(() -> CATALOG.hits.size() == 4);

        HttpResponse<String> fifth = send("POST", UPLOAD, "abc", bearer(Tokens.admin()));

        assertThat(fifth.statusCode()).isEqualTo(503);
        assertThat(fifth.headers().firstValue("Retry-After")).isPresent();
        assertThat(fifth.body()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        assertThat(running).allSatisfy(one -> assertThat(one.join().statusCode()).isEqualTo(200));
        assertThat(CATALOG.hits).hasSize(4);
        assertThat(send("POST", UPLOAD, "abc", bearer(Tokens.admin())).statusCode()).isEqualTo(200);
    }

    @Test
    void uploadsThatFailGiveTheirPlaceBack() throws Exception {
        for (int i = 0; i < 6; i++) {
            Socket socket = open("POST", UPLOAD, Tokens.admin(), 1000);
            socket.getOutputStream().write('a');
            Thread.sleep(50);
            socket.setSoLinger(true, 0);
            socket.close();
        }

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(send("POST", UPLOAD, "abc", bearer(Tokens.admin())).statusCode()).isEqualTo(200));
        for (int i = 0; i < 5; i++) {
            assertThat(send("POST", UPLOAD, "abc", bearer(Tokens.admin())).statusCode()).isEqualTo(200);
        }
    }

    private CompletableFuture<HttpResponse<String>> upload() {
        return HTTP.sendAsync(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + UPLOAD))
                .header("Authorization", "Bearer " + Tokens.admin())
                .POST(HttpRequest.BodyPublishers.ofString("abc"))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private int headersOnly(String method, String path, String token, int length) throws IOException {
        try (Socket socket = open(method, path, token, length)) {
            return status(socket);
        }
    }

    private Socket open(String method, String path, String token, int length) throws IOException {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(10_000);
        String authorization = token == null ? "" : "Authorization: Bearer " + token + "\r\n";
        socket.getOutputStream().write((method + " " + path + " HTTP/1.1\r\nHost: localhost\r\n" + authorization
                + "Content-Length: " + length + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        return socket;
    }

    private static int status(Socket socket) throws IOException {
        InputStream input = socket.getInputStream();
        return Integer.parseInt(new String(input.readNBytes(12), StandardCharsets.ISO_8859_1).substring(9));
    }
}

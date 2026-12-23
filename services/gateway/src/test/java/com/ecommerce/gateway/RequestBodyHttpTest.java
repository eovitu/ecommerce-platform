package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "gateway.body.timeout=700ms")
class RequestBodyHttpTest extends GatewayHttpTest {

    private static final String LOGIN = "/api/v1/auth/login";
    private static final int LIMIT = 64 * 1024;

    @Test
    void bodyUpToTheLimitArrivesWhole() {
        String body = "a".repeat(LIMIT);

        assertThat(send("POST", LOGIN, body).statusCode()).isEqualTo(200);

        assertThat(IDENTITY.hits.getFirst().body()).isEqualTo(body);
    }

    @Test
    void declaredSizeOverTheLimitIsRefused() {
        var response = send("POST", LOGIN, "a".repeat(LIMIT + 1));

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(IDENTITY.hits).isEmpty();
    }

    @Test
    void chunkedBodyIsCountedAndSmallOnesPass() throws Exception {
        assertThat(chunked(LIMIT / 1024 + 1)).isEqualTo(413);
        assertThat(IDENTITY.hits).isEmpty();

        assertThat(chunked(2)).isEqualTo(200);
        assertThat(IDENTITY.hits.getFirst().body()).hasSize(2048);
    }

    @Test
    void slowBodyDoesNotReachTheService() throws Exception {
        try (Socket socket = open("POST", LOGIN, "Content-Length: 1000\r\n")) {
            assertThat(status(socket)).isEqualTo(408);
        }
        assertThat(IDENTITY.hits).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"durante o envio", "antes da resposta", "durante a resposta"})
    void clientsThatGiveUpNeverOpenTheBreaker(String moment, CapturedOutput output) throws Exception {
        CATALOG.behaviour = hit -> moment.equals("durante a resposta")
                ? new StubService.Reply(200, "x".repeat(8_000_000), java.util.List.of(), 0)
                : StubService.Reply.of(200).after(300);
        for (int i = 0; i < 25; i++) {
            boolean sending = moment.equals("durante o envio");
            Socket socket = open("GET", "/api/v1/products", sending ? "Content-Length: 1000\r\n" : "");
            if (sending) {
                socket.getOutputStream().write('{');
            }
            Thread.sleep(60);
            // Com SO_LINGER zero o fechamento vira RST, como num cliente que caiu.
            socket.setSoLinger(true, 0);
            socket.close();
        }
        Thread.sleep(500);
        CATALOG.behaviour = hit -> StubService.Reply.of(200);

        assertThat(get("/api/v1/products").statusCode()).isEqualTo(200);
        assertThat(output).doesNotContain("service_call_failed", "unexpected_failure");
    }

    private int chunked(int kilobytes) throws IOException {
        try (Socket socket = open("POST", LOGIN, "Transfer-Encoding: chunked\r\n")) {
            byte[] chunk = ("400\r\n" + "a".repeat(1024) + "\r\n").getBytes(StandardCharsets.ISO_8859_1);
            for (int i = 0; i < kilobytes; i++) {
                socket.getOutputStream().write(chunk);
            }
            socket.getOutputStream().write("0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            return status(socket);
        }
    }

    private Socket open(String method, String path, String headers) throws IOException {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(10_000);
        socket.getOutputStream().write((method + " " + path + " HTTP/1.1\r\nHost: localhost\r\n" + headers + "\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        return socket;
    }

    private static int status(Socket socket) throws IOException {
        InputStream input = socket.getInputStream();
        return Integer.parseInt(new String(input.readNBytes(12), StandardCharsets.ISO_8859_1).substring(9));
    }
}

package com.ecommerce.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"server.netty.idle-timeout=600ms", "gateway.header-timeout=1s"})
class ConnectionTimeoutHttpTest extends GatewayHttpTest {

    private static final String REQUEST = "GET /api/v1/products HTTP/1.1\r\nHost: localhost\r\n\r\n";

    @Test
    void silentConnectionIsClosed() throws IOException {
        try (Socket socket = open()) {
            long began = System.nanoTime();
            assertThat(socket.getInputStream().read()).isEqualTo(-1);
            // Antes do prazo do cabeçalho: quem fechou foi o idle-timeout.
            assertThat((System.nanoTime() - began) / 1_000_000).isLessThan(950);
        }
    }

    @Test
    void headerSentDropByDropIsCutOff() throws IOException {
        try (Socket socket = open()) {
            assertThat(trickle(socket)).isTrue();
        }
    }

    @Test
    void theNextRequestOfAKeptConnectionHasADeadlineToo() throws IOException {
        try (Socket socket = open()) {
            write(socket, REQUEST);
            assertThat(readResponse(socket)).startsWith("HTTP/1.1 200");
            assertThat(trickle(socket)).isTrue();
        }
    }

    /** Maior que os dois prazos acima, inclusive com um segundo pedido já na fila. */
    @Test
    void slowResponsesAreNotCut() throws IOException {
        CATALOG.behaviour = hit -> StubService.Reply.of(200).after(1200);
        try (Socket socket = open()) {
            write(socket, REQUEST + REQUEST);
            assertThat(readResponse(socket)).startsWith("HTTP/1.1 200");
            assertThat(readResponse(socket)).startsWith("HTTP/1.1 200");
        }
    }

    private Socket open() throws IOException {
        Socket socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(5_000);
        return socket;
    }

    private static void write(Socket socket, String text) throws IOException {
        socket.getOutputStream().write(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** Um byte a cada 200 ms nunca deixa a conexão ociosa. Diz se o servidor a fechou mesmo assim. */
    private static boolean trickle(Socket socket) throws IOException {
        write(socket, "GET /api/v1/products HTTP/1.1\r\nX-Slow: ");
        socket.setSoTimeout(200);
        InputStream in = socket.getInputStream();
        OutputStream out = socket.getOutputStream();
        for (int i = 0; i < 25; i++) {
            try {
                out.write('a');
                if (in.read() == -1) {
                    return true;
                }
            } catch (SocketTimeoutException stillOpen) {
                continue;
            } catch (IOException reset) {
                return true;
            }
        }
        return false;
    }

    /** Lê uma resposta inteira do catálogo falso, cujo corpo é sempre o mesmo. */
    private static String readResponse(Socket socket) throws IOException {
        StringBuilder response = new StringBuilder();
        while (!response.toString().endsWith("{\"ok\":true}")) {
            int next = socket.getInputStream().read();
            assertThat(next).as(response.toString()).isNotEqualTo(-1);
            response.append((char) next);
        }
        return response.toString();
    }
}

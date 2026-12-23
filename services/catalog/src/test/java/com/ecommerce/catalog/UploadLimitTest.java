package com.ecommerce.catalog;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.ecommerce.platform.test.PostgresTestConfiguration;
import com.ecommerce.platform.test.TestJwtConfiguration;
import com.ecommerce.platform.test.TestTokens;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** Com servidor de verdade: o limite do multipart e o filtro de caminhos não existem no MockMvc. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.kafka.listener.auto-startup=false", "spring.data.redis.port=1",
                "catalog.media-dir=target/test-media"})
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class UploadLimitTest {

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void oversizedUploadGetsAReadableProblem() throws Exception {
        for (int megabytes : new int[] {6, 7}) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write("--x\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.jpg\"\r\n\r\n"
                    .getBytes(UTF_8));
            body.write(new byte[megabytes * 1024 * 1024]);
            body.write("\r\n--x--\r\n".getBytes(UTF_8));
            HttpRequest request = HttpRequest.newBuilder(uri("/api/v1/admin/products/" + UUID.randomUUID() + "/images"))
                    .header("Authorization", "Bearer " + TestTokens.admin(UUID.randomUUID()))
                    .header("Content-Type", "multipart/form-data; boundary=x")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
            assertThat(response.body()).contains("\"code\":\"IMAGE_TOO_LARGE\"", "correlationId");
        }
    }

    @Test
    void mediaRouteCannotLeaveItsDirectory() throws Exception {
        for (String path : new String[] {"..%2Fapplication.yml", "%2e%2e/application.yml",
                "..%5Capplication.yml", "..%252Fapplication.yml", "../../application.yml"}) {
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(uri("/api/v1/media/" + path)).build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).as(path).isIn(400, 401, 404);
            assertThat(response.body()).as(path).doesNotContain("spring:");
        }
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}

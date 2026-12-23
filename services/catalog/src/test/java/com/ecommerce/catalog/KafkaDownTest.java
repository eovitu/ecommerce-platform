package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.ecommerce.platform.test.PostgresTestConfiguration;
import com.ecommerce.platform.test.TestJwtConfiguration;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;

@Timeout(120)
class KafkaDownTest {

    @ParameterizedTest
    @ValueSource(strings = {"kafka.invalid:9092", "localhost:1"})
    void startsAndAnswersWithoutKafka(String kafka) throws Exception {
        try (var context = new SpringApplicationBuilder(CatalogApplication.class, PostgresTestConfiguration.class,
                TestJwtConfiguration.class)
                .run("--server.port=0", "--spring.kafka.bootstrap-servers=" + kafka);
                var client = HttpClient.newHttpClient()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/products"))
                    .timeout(Duration.ofSeconds(10)).build();

            assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        }
    }
}

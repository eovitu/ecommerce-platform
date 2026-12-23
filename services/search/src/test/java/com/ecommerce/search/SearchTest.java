package com.ecommerce.search;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.test.PostgresTestConfiguration;
import com.ecommerce.platform.test.TestJwtConfiguration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Elasticsearch e PostgreSQL de verdade. O worker fica parado: cada teste decide quando ele anda. */
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "search.indexing.enabled=false"})
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class, SearchTest.Containers.class})
@Timeout(120)
abstract class SearchTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {

        @Bean
        @ServiceConnection
        ElasticsearchContainer elasticsearch() {
            return new ElasticsearchContainer("docker.elastic.co/elasticsearch/elasticsearch:9.5.8")
                    .withEnv("xpack.security.enabled", "false")
                    .withEnv("xpack.ml.enabled", "false")
                    .withEnv("ingest.geoip.downloader.enabled", "false")
                    .withEnv("action.auto_create_index", "false")
                    .withEnv("cluster.routing.allocation.disk.threshold_enabled", "false")
                    .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m");
        }
    }

    static final UUID DESK = UUID.fromString("00000000-0000-4000-8000-00000000000a");
    static final UUID SOUND = UUID.fromString("00000000-0000-4000-8000-00000000000b");
    static final Map<UUID, String> CATEGORIES = Map.of(DESK, "Escritório", SOUND, "Áudio | Vídeo");

    @Autowired
    MockMvc http;
    @Autowired
    JdbcClient db;
    @Autowired
    JsonMapper json;
    @Autowired
    ProductStore products;
    @Autowired
    Indexer indexer;
    @Autowired
    Reindex reindex;
    @Autowired
    ProductIndex index;
    @Autowired
    Elastic elastic;

    private long clock;

    @BeforeEach
    void startEmpty() {
        elastic.find("GET", "/products-*/_alias", null).ifPresent(all -> all.propertyNames()
                .forEach(name -> elastic.find("DELETE", "/" + name, null)));
        db.sql("TRUNCATE product, reindex, processed_event").update();
        // A primeira volta cria o índice vazio.
        reindex.start();
        drain();
    }

    JsonNode data(String name, String description, String price, String status, UUID... categories) {
        return json.valueToTree(Map.of("name", name, "description", description, "price", price, "status", status,
                "categories", List.of(categories).stream()
                        .map(id -> Map.of("id", id.toString(), "name", CATEGORIES.get(id))).toList(),
                "images", List.of(Map.of("url", "/media/a.webp", "alt", "Foto")),
                "createdAt", "2026-12-22T17:00:%02dZ".formatted(clock++ % 60)));
    }

    UUID product(String name, String description, String price, UUID... categories) {
        UUID id = UUID.randomUUID();
        products.saveProduct(id, 0, data(name, description, price, "ACTIVE", categories));
        return id;
    }

    /** Leva tudo ao índice e deixa visível para a próxima busca. */
    void drain() {
        while (indexer.step()) {
            // Até acabar.
        }
        elastic.call("POST", "/products/_refresh", null);
    }

    JsonNode fetch(String url, Object... values) {
        try {
            return json.readTree(http.perform(get(url, values)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    List<String> names(String query) {
        return names(fetch("/api/v1/search?size=100&q={q}", query));
    }

    static List<String> names(JsonNode result) {
        List<String> names = new ArrayList<>();
        result.get("items").forEach(item -> names.add(item.get("name").asString()));
        return names;
    }
}

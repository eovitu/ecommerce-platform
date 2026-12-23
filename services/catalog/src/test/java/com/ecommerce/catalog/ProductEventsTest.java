package com.ecommerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.platform.test.EventContract;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

@Timeout(60)
class ProductEventsTest extends ApiTest {

    private record Recorded(String type, String aggregateType, String aggregateId, JsonNode payload) {

        long version() {
            return payload.get("aggregateVersion").asLong();
        }

        JsonNode data() {
            return payload.get("data");
        }
    }

    @Test
    void createEmitsOneUpsertedEventWithTheStateWritten() throws Exception {
        String desk = category("Mesa");
        Map<String, Object> body = productBody("Cabo", desk);
        body.put("price", "279.9");
        body.put("images", List.of(Map.of("url", "/media/a", "alt", "Frente"),
                Map.of("url", "/media/b", "alt", "Lado")));

        JsonNode created = create(body);

        Recorded event = single();
        assertThat(event.type()).isEqualTo("product.upserted");
        assertThat(event.aggregateType()).isEqualTo("catalog.product");
        assertThat(event.aggregateId()).isEqualTo(created.get("id").asString());
        assertThat(event.version()).isZero();
        assertThat(event.data().propertyNames()).containsExactlyInAnyOrder("name", "description", "price", "status",
                "categories", "images", "createdAt");
        for (String field : List.of("name", "description", "price", "status", "categories", "images", "createdAt")) {
            assertThat(event.data().get(field)).isEqualTo(created.get(field));
        }
    }

    @Test
    void updateEmitsOneUpsertedEventWithTheNewVersion() throws Exception {
        String desk = category("Mesa");
        String id = product("Original", desk);
        clearOutbox();
        Map<String, Object> update = productBody("Novo nome", desk);
        update.put("version", 0);

        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + id), update))).andExpect(status().isOk());

        Recorded event = single();
        assertThat(event.type()).isEqualTo("product.upserted");
        assertThat(event.version()).isEqualTo(1);
        assertThat(event.data().get("name").asString()).isEqualTo("Novo nome");
    }

    @Test
    void archiveTwiceEmitsOneArchivedEvent() throws Exception {
        String id = product("Sai", category("Mesa"));
        clearOutbox();

        archive(id);
        archive(id);

        Recorded event = single();
        assertThat(event.type()).isEqualTo("product.archived");
        assertThat(event.version()).isEqualTo(1);
        assertThat(event.data().get("status").asString()).isEqualTo("ARCHIVED");
    }

    @Test
    void rejectedWritesEmitNothing() throws Exception {
        String desk = category("Mesa");
        category("Cabos");
        String id = product("Original", desk);
        clearOutbox();
        Map<String, Object> stale = productBody("Alterado", desk);
        stale.put("version", 7);
        Map<String, Object> unknownCategory = productBody("Alterado", UUID.randomUUID().toString());
        unknownCategory.put("version", 0);

        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + id), stale))).andExpect(status().isConflict());
        http.perform(asAdmin(body(put(ADMIN_PRODUCTS + "/" + id), unknownCategory)))
                .andExpect(status().isUnprocessableContent());
        http.perform(asAdmin(body(post(ADMIN_PRODUCTS), productBody("x", desk))))
                .andExpect(status().isUnprocessableContent());
        http.perform(asAdmin(body(post(ADMIN_PRODUCTS), unknownCategory)))
                .andExpect(status().isUnprocessableContent());
        http.perform(asAdmin(post(ADMIN_PRODUCTS + "/" + UUID.randomUUID() + "/archive")))
                .andExpect(status().isNotFound());
        http.perform(asAdmin(body(put(ADMIN_CATEGORIES + "/" + desk), Map.of("name", "cabos"))))
                .andExpect(status().isConflict());
        http.perform(asAdmin(body(put(ADMIN_CATEGORIES + "/" + UUID.randomUUID()), Map.of("name", "Outra"))))
                .andExpect(status().isNotFound());
        http.perform(asAdmin(delete(ADMIN_CATEGORIES + "/" + desk))).andExpect(status().isConflict());

        assertThat(events()).isEmpty();
    }

    @Test
    void categoryRenameEmitsOneEventPerProductWithTheNewName() throws Exception {
        String desk = category("Mesa");
        String audio = category("Áudio");
        String first = product("Um", desk);
        String second = product("Dois", desk, audio);
        String archived = product("Três", desk);
        archive(archived);
        String other = product("Fora", audio);
        clearOutbox();

        rename(desk, "Escritório");

        List<Recorded> events = events();
        assertThat(events).extracting(Recorded::aggregateId).containsExactlyInAnyOrder(first, second, archived);
        assertThat(events).extracting(Recorded::type).containsOnly("product.upserted");
        for (Recorded event : events) {
            assertThat(categoryNames(event)).contains("Escritório").doesNotContain("Mesa");
            assertThat(event.version()).isEqualTo(version(event.aggregateId()));
        }
        assertThat(version(first)).isEqualTo(1);
        assertThat(version(archived)).isEqualTo(2);
        assertThat(version(other)).isZero();
    }

    @ParameterizedTest
    @CsvSource({"update,true", "update,false", "create,true", "create,false", "archive,true", "archive,false"})
    void concurrentProductWriteAndRenameNeverEndsWithTheOldName(String write, boolean writeFirst) throws Exception {
        String desk = category("Mesa");
        product("Vizinho", desk);
        String id = product("Original", desk);
        Callable<Integer> productWrite = productWrite(write, id, desk);
        Callable<Integer> rename = () -> http.perform(asAdmin(body(put(ADMIN_CATEGORIES + "/" + desk),
                Map.of("name", "Escritório")))).andReturn().getResponse().getStatus();

        List<Integer> statuses = writeFirst ? queued(productWrite, rename) : queued(rename, productWrite);

        // Uma atualização com a versão lida antes da renomeação perde com 409.
        assertThat(statuses).allMatch(code -> code < 300 || (code == 409 && write.equals("update") && !writeFirst));
        for (String productId : jdbc.sql("SELECT id::text FROM product").query(String.class).list()) {
            List<Recorded> events = events().stream().filter(event -> event.aggregateId().equals(productId)).toList();
            assertThat(events).extracting(Recorded::version).doesNotHaveDuplicates();
            Recorded last = events.stream().max((a, b) -> Long.compare(a.version(), b.version())).orElseThrow();
            assertThat(categoryNames(last)).containsExactly("Escritório");
            assertThat(last.version()).isEqualTo(version(productId));
        }
    }

    private Callable<Integer> productWrite(String write, String id, String category) {
        var request = switch (write) {
            case "create" -> body(post(ADMIN_PRODUCTS), productBody("Novo", category));
            case "update" -> {
                Map<String, Object> update = productBody("Alterado", category);
                update.put("version", 0);
                yield body(put(ADMIN_PRODUCTS + "/" + id), update);
            }
            default -> post(ADMIN_PRODUCTS + "/" + id + "/archive");
        };
        return () -> http.perform(asAdmin(request)).andReturn().getResponse().getStatus();
    }

    /**
     * Segura o outbox para que a primeira requisição pare já com os seus locks, e só então solta a
     * segunda, que assim disputa de fato com uma transação aberta.
     */
    private List<Integer> queued(Callable<Integer> first, Callable<Integer> second) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2); Connection gate = dataSource.getConnection()) {
            gate.setAutoCommit(false);
            List<Future<Integer>> futures = new ArrayList<>();
            try (Statement statement = gate.createStatement()) {
                statement.execute("LOCK TABLE outbox_event IN EXCLUSIVE MODE");
                futures.add(pool.submit(first));
                awaitWaiting(1);
                futures.add(pool.submit(second));
                awaitWaiting(2);
            } finally {
                gate.rollback();
                gate.setAutoCommit(true);
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            return statuses;
        }
    }

    private void awaitWaiting(int requests) {
        Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.sql("SELECT count(*) FROM "
                + "pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'")
                .query(Integer.class).single() >= requests);
    }

    private void rename(String categoryId, String name) throws Exception {
        http.perform(asAdmin(body(put(ADMIN_CATEGORIES + "/" + categoryId), Map.of("name", name))))
                .andExpect(status().isOk());
    }

    private static List<String> categoryNames(Recorded event) {
        List<String> names = new ArrayList<>();
        event.data().get("categories").forEach(category -> names.add(category.get("name").asString()));
        return names;
    }

    private long version(String productId) {
        return jdbc.sql("SELECT version FROM product WHERE id = :id").param("id", UUID.fromString(productId))
                .query(Long.class).single();
    }

    private void clearOutbox() {
        jdbc.sql("TRUNCATE outbox_event").update();
    }

    private Recorded single() {
        List<Recorded> events = events();
        assertThat(events).hasSize(1);
        return events.getFirst();
    }

    /** Todo evento lido aqui também é conferido com o JSON Schema. */
    private List<Recorded> events() {
        return jdbc.sql("SELECT id, type, aggregatetype, aggregateid, payload::text AS payload FROM outbox_event "
                        + "ORDER BY created_at")
                .query((row, number) -> {
                    String payload = row.getString("payload");
                    JsonNode node = json.readTree(payload);
                    try {
                        EventContract.verify(row.getString("type"), payload);
                    } catch (java.io.IOException exception) {
                        throw new java.io.UncheckedIOException(exception);
                    }
                    assertThat(node.get("eventId").asString()).isEqualTo(row.getString("id"));
                    assertThat(node.get("eventType").asString()).isEqualTo(row.getString("type"));
                    assertThat(node.get("aggregateId").asString()).isEqualTo(row.getString("aggregateid"));
                    return new Recorded(row.getString("type"), row.getString("aggregatetype"),
                            row.getString("aggregateid"), node);
                }).list();
    }
}

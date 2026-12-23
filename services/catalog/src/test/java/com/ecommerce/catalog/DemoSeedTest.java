package com.ecommerce.catalog;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ecommerce.platform.test.EventContract;
import com.ecommerce.platform.test.PostgresTestConfiguration;
import com.ecommerce.platform.test.TestJwtConfiguration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(properties = {"catalog.seed-demo=true", "catalog.seed-file=classpath:demo/seed-test.json",
        "catalog.seed-reviews-file=classpath:demo/reviews-test.json",
        "spring.kafka.listener.auto-startup=false"})
@Import({PostgresTestConfiguration.class, TestJwtConfiguration.class})
class DemoSeedTest {

    private final ApplicationArguments noArguments = new DefaultApplicationArguments();

    @Autowired
    private JdbcClient jdbc;

    @MockitoSpyBean
    private CatalogCache cache;

    @Autowired
    private ApplicationRunner demoSeed;

    @BeforeEach
    void freshSeed() throws Exception {
        jdbc.sql("TRUNCATE review, product_category, product_image, product, category, outbox_event").update();
        demoSeed.run(noArguments);
    }

    @Test
    void seedsOnceWithDeterministicIds() throws Exception {
        assertThat(ids("product")).containsExactlyInAnyOrder(id("product:mouse-sem-fio"), id("product:teclado-mecanico"),
                id("product:cabo-trancado"));
        assertThat(ids("category")).containsExactlyInAnyOrder(id("category:perifericos"), id("category:audio"),
                id("category:mesa"), id("category:cabos"));
        assertThat(count("product_category")).isEqualTo(4);
        assertThat(count("product_image")).isEqualTo(3);
        assertThat(jdbc.sql("SELECT name || ' ' || price FROM product WHERE id = :id")
                .param("id", id("product:cabo-trancado")).query(String.class).single()).isEqualTo("Cabo trançado 279.90");

        assertThat(count("outbox_event")).isEqualTo(3);
        for (var event : jdbc.sql("SELECT type, payload::text AS payload FROM outbox_event").query().listOfRows()) {
            assertThat(event.get("type")).isEqualTo("product.upserted");
            EventContract.verify("product.upserted", (String) event.get("payload"));
        }

        jdbc.sql("UPDATE product SET name = 'Editado' WHERE id = :id").param("id", id("product:cabo-trancado")).update();
        demoSeed.run(noArguments);
        assertThat(count("product")).isEqualTo(3);
        assertThat(count("product_category")).isEqualTo(4);
        assertThat(count("product_image")).isEqualTo(3);
        assertThat(count("outbox_event")).isEqualTo(3);
        assertThat(jdbc.sql("SELECT name FROM product WHERE id = :id")
                .param("id", id("product:cabo-trancado")).query(String.class).single()).isEqualTo("Editado");
    }

    @Test
    void anOldDatabaseGainsPhotosWithoutUndoingChanges() throws Exception {
        // Como o seed antigo deixava: sem imagem e na versão 0.
        jdbc.sql("DELETE FROM product_image").update();
        jdbc.sql("UPDATE product SET description = 'Antiga'").update();
        jdbc.sql("UPDATE product SET version = 3 WHERE id = :id").param("id", id("product:teclado-mecanico")).update();
        jdbc.sql("DELETE FROM outbox_event").update();

        demoSeed.run(noArguments);
        demoSeed.run(noArguments);

        assertThat(state("mouse-sem-fio")).isEqualTo("1 Descrição nova do mouse. 2");
        // Alterado pelo admin, e o item sem foto no arquivo: ficam como estavam.
        assertThat(state("teclado-mecanico")).isEqualTo("3 Antiga 0");
        assertThat(state("cabo-trancado")).isEqualTo("0 Antiga 0");
        String payload = jdbc.sql("SELECT payload::text FROM outbox_event").query(String.class).single();
        EventContract.verify("product.upserted", payload);
        assertThat(payload).contains("mouse-sem-fio-2-800.webp");
    }

    @Test
    void anImageAddedByTheAdminIsKept() throws Exception {
        jdbc.sql("DELETE FROM product_image WHERE product_id = :id").param("id", id("product:mouse-sem-fio"))
                .update();
        jdbc.sql("INSERT INTO product_image VALUES (:id, 0, '/media/minha.jpg', 'Minha')")
                .param("id", id("product:mouse-sem-fio")).update();

        demoSeed.run(noArguments);

        assertThat(state("mouse-sem-fio")).endsWith(" 1");
        assertThat(count("outbox_event")).isEqualTo(3);
    }

    @Test
    void seedsReviewsOnceForTheProductsThatExist() throws Exception {
        assertThat(count("review")).isEqualTo(2);
        assertThat(jdbc.sql("SELECT rating || ' ' || author || ' ' || featured || ' ' || "
                        + "round(extract(epoch FROM now() - created_at) / 86400) FROM review WHERE product_id = :id")
                .param("id", id("product:mouse-sem-fio")).query(String.class).single())
                .isEqualTo("5 Lívia M. true 3");
        List<UUID> first = ids("review");

        demoSeed.run(noArguments);

        assertThat(ids("review")).containsExactlyInAnyOrderElementsOf(first);
    }

    /** Banco que já tinha produtos antes das avaliações existirem. */
    @Test
    void aDatabaseWithProductsGainsTheReviewsAndDropsTheCache() throws Exception {
        jdbc.sql("DELETE FROM review").update();
        clearInvocations(cache);

        demoSeed.run(noArguments);

        assertThat(count("review")).isEqualTo(2);
        verify(cache).invalidateAll();

        clearInvocations(cache);
        demoSeed.run(noArguments);
        verify(cache, never()).invalidateAll();
    }

    private String state(String slug) {
        return jdbc.sql("SELECT p.version || ' ' || p.description || ' ' || "
                        + "(SELECT count(*) FROM product_image i WHERE i.product_id = p.id) "
                        + "FROM product p WHERE p.id = :id")
                .param("id", id("product:" + slug)).query(String.class).single();
    }

    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(UTF_8));
    }

    private List<UUID> ids(String table) {
        return jdbc.sql("SELECT id FROM " + table).query(UUID.class).list();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}

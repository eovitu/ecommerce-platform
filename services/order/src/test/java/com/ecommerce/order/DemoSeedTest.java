package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class DemoSeedTest extends IntegrationTest {

    @Autowired
    private AutowireCapableBeanFactory beans;
    @Autowired
    private JsonMapper json;

    @Test
    void seedsTheFifteenProductsOnlyWhenStockIsEmpty() {
        DemoSeed seed = beans.createBean(DemoSeed.class);

        seed.run(new DefaultApplicationArguments());

        assertEquals(15, count("stock"));
        assertStock(id("teclado-mecanico"), 100, 0);
        assertStock(id("teclado-edicao-limitada"), 1, 0);
        assertStock(id("luminaria-de-mesa"), 0, 0);
        assertEquals(15, count("outbox_event"));
        assertEquals(List.of("true:0"), events(id("teclado-mecanico")));
        assertEquals(List.of("false:0"), events(id("luminaria-de-mesa")));
        db.sql("UPDATE stock SET total_quantity = 7").update();
        seed.run(new DefaultApplicationArguments());
        assertStock(id("teclado-mecanico"), 7, 0);
        assertEquals(15, count("outbox_event"));
    }

    @Test
    void demoProductsMatchTheCatalog() {
        JsonNode catalog = json.readTree(Path.of("../catalog/src/main/resources/demo/products.json").toFile());
        List<String> expected = new ArrayList<>();
        catalog.forEach(product -> expected.add(String.join(" | ", product.get("slug").asString(),
                product.get("name").asString(), product.get("price").asString(),
                product.at("/images/0/url").asString())));

        assertEquals(expected, DemoHistory.PRODUCTS.stream().map(product -> String.join(" | ", product.slug(),
                product.name(), product.price(), "/api/v1/media/" + product.slug() + "-1-800.webp")).toList());

        beans.createBean(DemoSeed.class).run(new DefaultApplicationArguments());
        assertEquals(catalog.size(), count("stock"));
        catalog.forEach(product -> assertEquals(1,
                count("stock WHERE product_id = '" + id(product.get("slug").asString()) + "'"),
                product.get("slug").asString()));
    }

    @Test
    void createsSixtyDaysOfHistoryWithoutTouchingStockOrPublishingEvents() {
        beans.createBean(DemoSeed.class).run(new DefaultApplicationArguments());

        assertEquals(260, count("orders"));
        assertEquals(15, count("outbox_event"));
        assertEquals(0, count("stock WHERE reserved_quantity <> 0 OR total_quantity NOT IN (0, 1, 100)"));
        assertEquals(0, count("stock_reservation"));
        assertEquals(14, count("(SELECT DISTINCT user_id, customer_name FROM orders) AS customers"));
        assertEquals(0, count("orders WHERE status = 'AGUARDANDO_PAGAMENTO'"));
        assertEquals(2, count("orders WHERE status = 'RECONCILIACAO_PENDENTE'"));
        assertEquals(8, count("orders WHERE status = 'PAGO'"));
        assertEquals(12, count("orders WHERE status = 'ENVIADO'"));
        assertTrue(count("orders WHERE status = 'ENTREGUE'") > 180);
        assertTrue(count("orders WHERE status = 'CANCELADO'") > 5);
        assertEquals(0, count("orders WHERE created_at > now() OR updated_at > now() "
                + "OR created_at < now() - interval '61 days'"));
        assertEquals(0, count("payment WHERE updated_at > now()"));
        assertEquals(0, count("orders o WHERE total <> (SELECT sum(unit_price * quantity) FROM order_item "
                + "WHERE order_id = o.id)"));
        assertEquals(0, count("orders o JOIN payment p ON p.order_id = o.id WHERE p.status <> CASE "
                + "WHEN o.status IN ('PAGO', 'ENVIADO', 'ENTREGUE') THEN 'CONFIRMADO' ELSE o.status END"));
        // Fim de semana vende mais, e a metade recente vende mais que a antiga.
        double weekend = perDay("extract(isodow FROM created_at AT TIME ZONE 'America/Sao_Paulo') > 5");
        double weekdays = perDay("extract(isodow FROM created_at AT TIME ZONE 'America/Sao_Paulo') <= 5");
        assertTrue(weekend > weekdays, weekend + " " + weekdays);
        assertTrue(count("orders WHERE created_at > now() - interval '30 days'") > 130);
        assertEquals(200, send(asAdmin(get("/api/v1/admin/orders?limit=100"))).status());
    }

    @Test
    void historyIsReproducibleAndOnlyForAnEmptyOrderTable() {
        DemoSeed seed = beans.createBean(DemoSeed.class);
        seed.run(new DefaultApplicationArguments());
        List<String> first = history();

        seed.run(new DefaultApplicationArguments());
        assertEquals(first, history());

        db.sql("TRUNCATE payment_attempt, stock_reservation, payment, order_item, orders").update();
        seed.run(new DefaultApplicationArguments());
        assertEquals(first, history());
    }

    private List<String> history() {
        // Sem o horário: os pedidos de hoje dependem da hora em que o seed roda.
        return db.sql("SELECT id || ' ' || user_id || ' ' || total || ' ' || status FROM orders ORDER BY id")
                .query(String.class).list();
    }

    private double perDay(String days) {
        return db.sql("SELECT count(*)::float8 / count(DISTINCT (created_at AT TIME ZONE 'America/Sao_Paulo')::date) "
                + "FROM orders WHERE " + days).query(Double.class).single();
    }

    private static UUID id(String slug) {
        return UUID.nameUUIDFromBytes(("product:" + slug).getBytes(StandardCharsets.UTF_8));
    }
}

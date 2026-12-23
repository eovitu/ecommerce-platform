package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.ecommerce.platform.test.TestTokens;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

class AdminStockTest extends IntegrationTest {

    @Test
    void itemsCarryTheReplicaData() {
        UUID id = stocked("Teclado", "349.9", 8);
        db.sql("UPDATE product_replica SET image_url = '/api/v1/media/a-800.jpg'").update();
        place(UUID.randomUUID(), id, 3);

        JsonNode item = stock("").get("items").get(0);

        assertEquals(id.toString(), item.get("productId").asString());
        assertEquals("Teclado", item.get("name").asString());
        assertEquals("/api/v1/media/a-800.jpg", item.get("imageUrl").asString());
        assertTrue(item.get("price").isString());
        assertEquals("349.90", item.get("price").asString());
        assertEquals(8, item.get("totalQuantity").asInt());
        assertEquals(3, item.get("reservedQuantity").asInt());
        assertEquals(5, item.get("availableQuantity").asInt());
    }

    @Test
    void listsActiveProductsUnlessArchivedOnesAreAsked() {
        stocked("Ativo", "10.00", 2);
        UUID archived = stocked("Arquivado", "10.00", 2);
        replica(archived, "Arquivado", "10.00", "ARCHIVED");
        // Produto novo, que nunca recebeu reposição, e estoque que ainda não tem réplica.
        replica(UUID.randomUUID(), "Novo", "10.00", "ACTIVE");
        db.sql("INSERT INTO stock (product_id, total_quantity) VALUES (:id, 1)").param("id", UUID.randomUUID())
                .update();

        assertEquals(List.of("Ativo", "Novo"), names(stock("")));
        JsonNode all = stock("?includeArchived=true");
        assertEquals(List.of("null", "Arquivado", "Ativo", "Novo"), names(all));
        assertTrue(all.get("items").get(0).get("price").isNull());
        assertEquals(0, all.get("items").get(3).get("totalQuantity").asInt());
    }

    @Test
    void filtersByNameAndLevel() {
        stocked("Mouse sem fio", "10.00", 0);
        stocked("Mouse pad 100%", "10.00", 5);
        stocked("Teclado", "10.00", 6);
        stocked("Fone_x", "10.00", 1);

        assertEquals(List.of("Mouse pad 100%", "Mouse sem fio"), names(stock("?q=MOUSE")));
        assertEquals(List.of("Mouse pad 100%"), names(search("%")));
        assertEquals(List.of("Fone_x"), names(search("_")));
        assertEquals(List.of("Mouse sem fio"), names(stock("?level=OUT_OF_STOCK")));
        assertEquals(List.of("Fone_x", "Mouse pad 100%"), names(stock("?level=LOW_STOCK")));
        assertEquals(List.of("Mouse pad 100%"), names(stock("?level=LOW_STOCK&q=mouse")));
        assertEquals(400, send(asAdmin(get("/api/v1/admin/stock?level=IN_STOCK_X"))).status());
        assertEquals(422, send(asAdmin(get("/api/v1/admin/stock?q=" + "a".repeat(256)))).status());
    }

    @Test
    void pagesByNameAndIdWithoutRepeatingOrSkipping() {
        for (String name : List.of("C", "A|x", "B", "B", "B", "Á")) {
            stocked(name, "10.00", 3);
        }
        List<String> expected = db.sql("SELECT name || product_id FROM product_replica ORDER BY name, product_id")
                .query(String.class).list();

        List<String> seen = new ArrayList<>();
        String cursor = "";
        do {
            JsonNode page = stock("?limit=2" + cursor);
            page.get("items").forEach(n -> seen.add(n.get("name").asString() + n.get("productId").asString()));
            cursor = page.get("nextCursor").isNull() ? null : "&cursor=" + page.get("nextCursor").asString();
        } while (cursor != null);

        assertEquals(expected, seen);
        for (String bad : List.of("x", "!!!", "YWJj")) {
            Result refused = send(asAdmin(get("/api/v1/admin/stock?cursor=" + bad)));
            assertEquals(422, refused.status(), refused.body());
            assertEquals("INVALID_CURSOR", refused.code());
        }
    }

    @Test
    void listsReplenishmentsNewestFirstByPages() {
        UUID product = stocked("Teclado", "10.00", 0);
        UUID admin = UUID.randomUUID();
        for (int quantity = 1; quantity <= 3; quantity++) {
            Result added = send(post("/api/v1/admin/stock/" + product + "/replenishments")
                    .header("Authorization", "Bearer " + TestTokens.admin(admin)).header("Idempotency-Key", key())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"quantity\":" + quantity + ",\"reason\":\"Entrada " + quantity + "\"}"));
            assertEquals(200, added.status(), added.body());
        }

        JsonNode first = history(product, "?limit=2");
        JsonNode second = history(product, "?limit=2&cursor=" + first.get("nextCursor").asString());

        assertEquals(2, first.get("items").size());
        assertEquals(1, second.get("items").size());
        assertTrue(second.get("nextCursor").isNull());
        JsonNode newest = first.get("items").get(0);
        assertEquals(3, newest.get("quantity").asInt());
        assertEquals("Entrada 3", newest.get("reason").asString());
        assertEquals(admin.toString(), newest.get("actorId").asString());
        Instant.parse(newest.get("createdAt").asString());
        assertEquals(1, second.get("items").get(0).get("quantity").asInt());
    }

    @Test
    void replenishmentHistoryOfAnUnknownProductIsNotFound() {
        UUID fresh = UUID.randomUUID();
        replica(fresh, "Novo", "10.00", "ACTIVE");

        assertEquals(0, history(fresh, "").get("items").size());
        Result unknown = send(asAdmin(get("/api/v1/admin/stock/" + UUID.randomUUID() + "/replenishments")));
        assertEquals(404, unknown.status());
        assertEquals("PRODUCT_NOT_FOUND", unknown.code());
        assertEquals(422, send(asAdmin(get("/api/v1/admin/stock/" + fresh + "/replenishments?limit=101"))).status());
    }

    private UUID stocked(String name, String price, int quantity) {
        UUID id = product(price, quantity);
        replica(id, name, price, "ACTIVE");
        return id;
    }

    private JsonNode stock(String query) {
        Result result = send(asAdmin(get("/api/v1/admin/stock" + query)));
        assertEquals(200, result.status(), result.body());
        return result.json();
    }

    private JsonNode search(String q) {
        Result result = send(asAdmin(get("/api/v1/admin/stock").param("q", q)));
        assertEquals(200, result.status(), result.body());
        return result.json();
    }

    private JsonNode history(UUID product, String query) {
        Result result = send(asAdmin(get("/api/v1/admin/stock/" + product + "/replenishments" + query)));
        assertEquals(200, result.status(), result.body());
        return result.json();
    }

    private static List<String> names(JsonNode page) {
        List<String> names = new ArrayList<>();
        page.get("items").forEach(node -> names.add(node.get("name").isNull() ? "null" : node.get("name").asString()));
        return names;
    }
}

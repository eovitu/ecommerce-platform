package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.ecommerce.platform.test.TestTokens;
import com.ecommerce.platform.web.CurrentUser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

class AdminOrdersTest extends IntegrationTest {

    @Autowired
    private CheckoutService checkouts;

    private final UUID user = UUID.randomUUID();

    @Test
    void onlyAdminResponsesCarryTheCustomer() {
        UUID product = product("10.00", 5);
        String key = key();
        String body = cart(item(product, 1, "10.00"));
        Result created = checkout(user, key, body);
        UUID order = UUID.fromString(created.json().get("id").asString());

        for (Result mine : List.of(created, checkout(user, key, body), order(user, order))) {
            assertFalse(mine.body().contains("customer"), mine.body());
            assertFalse(mine.body().contains("Pessoa de Teste"), mine.body());
        }
        assertFalse(send(as(get("/api/v1/orders"), user)).body().contains("customer"));
        assertEquals(0, count("idempotency_key WHERE response_body::text LIKE '%customer%'"));

        assertCustomer(admin("/" + order), "Pessoa de Teste");
        assertCustomer(admin("").get("items").get(0), "Pessoa de Teste");

        attemptAndSettle(order);
        for (String action : List.of("ship", "deliver")) {
            Result moved = send(asAdmin(post("/api/v1/admin/orders/" + order + "/" + action)));
            assertEquals(200, moved.status(), moved.body());
            assertCustomer(moved.json(), "Pessoa de Teste");
        }
    }

    @Test
    void storesTheNameOfThePurchaseMomentWithALimit() {
        UUID product = product("10.00", 5);
        String name = "Ana\u0000 " + "á".repeat(300);
        var request = new CheckoutRequest(List.of(new CheckoutItem(product, 1, "10.00")));

        checkouts.checkout(new CurrentUser(user, name, false), key(), request);
        checkouts.checkout(new CurrentUser(UUID.randomUUID(), null, false), key(), request);

        assertEquals(("Ana " + "á".repeat(300)).substring(0, 255), db.sql(
                "SELECT customer_name FROM orders WHERE user_id = :user").param("user", user)
                .query(String.class).single());
        // Token sem nome não inventa um.
        List<JsonNode> names = new ArrayList<>();
        admin("").get("items").forEach(node -> names.add(node.get("customer").get("name")));
        assertEquals(1, names.stream().filter(JsonNode::isNull).count());
    }

    @Test
    void searchesByExactIdOrByPartOfTheName() {
        UUID product = product("10.00", 20);
        UUID maria = named(product, "Maria Souza");
        UUID joao = named(product, "João 100%_certo");
        UUID other = named(product, "Outra Pessoa");

        assertEquals(List.of(maria), search("maria"));
        assertEquals(List.of(maria), search("  SOUZA "));
        assertEquals(List.of(joao), search("JOÃO"));
        assertEquals(List.of(joao), search("%25_c"));
        assertEquals(List.of(), search("a_i"));
        assertEquals(List.of(other), search(other.toString()));
        assertEquals(List.of(other), search(other.toString().toUpperCase()));
        assertEquals(List.of(), search(other.toString().substring(0, 13)));
        assertEquals(List.of(), search(UUID.randomUUID().toString()));
        assertEquals(3, search("").size());
        assertEquals(List.of(maria), ids(admin("?q=maria&status=AGUARDANDO_PAGAMENTO")));
        assertEquals(List.of(), ids(admin("?q=maria&status=PAGO")));
        assertEquals(422, send(asAdmin(get("/api/v1/admin/orders?q=" + "a".repeat(256)))).status());
        assertEquals(422, send(asAdmin(get("/api/v1/admin/orders").param("q", "a\u0000b"))).status());
    }

    @Test
    void adminRoutesRefuseAnonymousAndCustomers() {
        for (String path : List.of("/orders", "/orders/" + UUID.randomUUID(), "/stock",
                "/stock/" + UUID.randomUUID() + "/replenishments", "/sales")) {
            assertEquals(401, send(get("/api/v1/admin" + path)).status(), path);
            assertEquals(403, send(get("/api/v1/admin" + path)
                    .header("Authorization", "Bearer " + TestTokens.user(user))).status(), path);
        }
    }

    private void attemptAndSettle(UUID order) {
        makeDue(attempt(user, order, "APROVAR"));
        settlement.settleDue();
    }

    private UUID named(UUID product, String name) {
        UUID order = place(UUID.randomUUID(), product, 1);
        db.sql("UPDATE orders SET customer_name = :name WHERE id = :id").param("name", name).param("id", order)
                .update();
        return order;
    }

    private void assertCustomer(JsonNode order, String name) {
        assertEquals(name, order.get("customer").get("name").asString(), order.toString());
        assertTrue(order.get("customer").get("id").asString().equals(user.toString()), order.toString());
    }

    private JsonNode admin(String suffix) {
        Result result = send(asAdmin(get("/api/v1/admin/orders" + suffix)));
        assertEquals(200, result.status(), result.body());
        return result.json();
    }

    private List<UUID> search(String q) {
        // Na URL montada como texto, %25 vira um % de verdade; o resto vai como está.
        String text = q.replace("%25", "%");
        Result result = send(asAdmin(get("/api/v1/admin/orders").param("q", text)));
        assertEquals(200, result.status(), result.body());
        return ids(result.json());
    }

    private static List<UUID> ids(JsonNode page) {
        List<UUID> ids = new ArrayList<>();
        page.get("items").forEach(node -> ids.add(UUID.fromString(node.get("id").asString())));
        return ids;
    }
}

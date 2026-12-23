package com.ecommerce.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class AdminSalesTest extends IntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    @Test
    void countsSalesByTheDayOfTheApprovedPaymentInSaoPaulo() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        replica(a, "Teclado", "100.00", "ACTIVE");
        db.sql("UPDATE product_replica SET image_url = '/api/v1/media/a-800.jpg'").update();

        // 23h59 do dia 10 e 0h do dia 11 em São Paulo (UTC-3).
        sale("PAGO", "2026-03-01T12:00:00Z", "2026-03-11T02:59:59Z", a, 2, "100.00");
        sale("ENVIADO", "2026-03-11T03:00:00Z", "2026-03-11T03:00:00Z", b, 1, "50.00");
        sale("ENTREGUE", "2026-03-12T12:00:00Z", "2026-03-12T12:00:00Z", a, 1, "100.00");
        // Não são venda: cancelado, em reconciliação e reembolsado.
        sale("CANCELADO", "2026-03-11T12:00:00Z", "2026-03-11T12:00:00Z", a, 1, "100.00");
        sale("RECONCILIACAO_PENDENTE", "2026-03-11T12:00:00Z", "2026-03-11T12:00:00Z", a, 1, "100.00");
        sale("REEMBOLSADO", "2026-03-11T12:00:00Z", "2026-03-11T12:00:00Z", a, 1, "100.00");
        // Período anterior: 8 a 10, menos o que caiu no dia 10 (conta no atual).
        sale("ENTREGUE", "2026-03-07T12:00:00Z", "2026-03-07T12:00:00Z", a, 3, "10.00");

        JsonNode sales = sales("?from=2026-03-10&to=2026-03-12");

        assertEquals("2026-03-10", sales.get("from").asString());
        assertEquals("2026-03-12", sales.get("to").asString());
        assertTrue(sales.get("revenue").isString());
        assertEquals("350.00", sales.get("revenue").asString());
        assertEquals(3, sales.get("orders").asInt());
        assertEquals("116.67", sales.get("averageTicket").asString());
        assertEquals("30.00", sales.get("previous").get("revenue").asString());
        assertEquals(1, sales.get("previous").get("orders").asInt());
        assertEquals("30.00", sales.get("previous").get("averageTicket").asString());

        assertEquals(List.of("2026-03-10 200.00 1", "2026-03-11 50.00 1", "2026-03-12 100.00 1"), daily(sales));

        JsonNode top = sales.get("topProducts");
        assertEquals(2, top.size());
        assertEquals(a.toString(), top.get(0).get("productId").asString());
        assertEquals("Teclado", top.get(0).get("name").asString());
        assertEquals("/api/v1/media/a-800.jpg", top.get(0).get("imageUrl").asString());
        assertEquals(3, top.get(0).get("quantity").asInt());
        assertEquals("300.00", top.get(0).get("revenue").asString());
        // Sem réplica, vale o nome gravado no item.
        assertEquals("Item", top.get(1).get("name").asString());
        assertTrue(top.get(1).get("imageUrl").isNull());

        List<String> status = new ArrayList<>();
        sales.get("byStatus").forEach(n -> status.add(n.get("status").asString() + " " + n.get("count").asInt()));
        // Criados no período: a venda paga no dia 10 foi criada no dia 1.
        assertEquals(List.of("ENVIADO 1", "ENTREGUE 1", "CANCELADO 1", "RECONCILIACAO_PENDENTE 1", "REEMBOLSADO 1"),
                status);
    }

    @Test
    void keepsTheTenBestProducts() {
        for (int index = 1; index <= 12; index++) {
            sale("PAGO", "2026-03-11T12:00:00Z", "2026-03-11T12:00:00Z", UUID.randomUUID(), 1, index + ".00");
        }

        JsonNode top = sales("?from=2026-03-11&to=2026-03-11").get("topProducts");

        assertEquals(10, top.size());
        assertEquals("12.00", top.get(0).get("revenue").asString());
        assertEquals("3.00", top.get(9).get("revenue").asString());
    }

    @Test
    void defaultsToTheLastThirtyDaysWithZeros() {
        LocalDate today = LocalDate.now(ZONE);
        OffsetDateTime now = OffsetDateTime.now();
        sale("PAGO", now.toString(), now.toString(), UUID.randomUUID(), 1, "10.00");

        JsonNode sales = sales("");

        assertEquals(today.minusDays(29).toString(), sales.get("from").asString());
        assertEquals(today.toString(), sales.get("to").asString());
        assertEquals(30, sales.get("daily").size());
        assertEquals(today + " 10.00 1", daily(sales).getLast());
        assertEquals(today.minusDays(29) + " 0.00 0", daily(sales).getFirst());
        assertEquals("0.00", sales.get("previous").get("revenue").asString());
        assertEquals("0.00", sales.get("previous").get("averageTicket").asString());

        // Só um dos lados: o outro vem do padrão.
        String recent = today.minusDays(3).toString();
        assertEquals(4, sales("?from=" + recent).get("daily").size());
        assertEquals("2026-03-02", sales("?to=2026-03-31").get("from").asString());
    }

    @Test
    void limitsThePeriod() {
        assertEquals(366, sales("?from=2026-01-01&to=2027-01-01").get("daily").size());
        for (String query : List.of("?from=2026-01-01&to=2027-01-02", "?from=2026-03-02&to=2026-03-01",
                "?from=1000-01-01&to=1000-01-02", "?from=%2B10000-01-01&to=%2B10000-01-02")) {
            Result refused = send(asAdmin(get("/api/v1/admin/sales" + query)));
            assertTrue(refused.status() == 422 || refused.status() == 400, query + " " + refused.body());
        }
        assertEquals(400, send(asAdmin(get("/api/v1/admin/sales?from=01/03/2026"))).status());
        assertEquals(400, send(asAdmin(get("/api/v1/admin/sales?from=2026-02-30"))).status());
    }

    private void sale(String status, String created, String paid, UUID product, int quantity, String price) {
        UUID id = UUID.randomUUID();
        db.sql("""
                INSERT INTO orders (id, user_id, customer_name, status, total, expires_at, created_at)
                VALUES (:id, :user, 'Cliente', :status, CAST(:price AS numeric) * :quantity,
                        CAST(:created AS timestamptz), CAST(:created AS timestamptz))
                """).param("id", id).param("user", UUID.randomUUID()).param("status", status)
                .param("price", price).param("quantity", quantity).param("created", created).update();
        db.sql("""
                INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity)
                VALUES (:id, :product, 'Item', CAST(:price AS numeric), :quantity)
                """).param("id", id).param("product", product).param("price", price).param("quantity", quantity)
                .update();
        String payment = switch (status) {
            case "CANCELADO", "RECONCILIACAO_PENDENTE", "REEMBOLSADO" -> status;
            default -> "CONFIRMADO";
        };
        db.sql("INSERT INTO payment (order_id, status, updated_at) VALUES (:id, :status, CAST(:paid AS timestamptz))")
                .param("id", id).param("status", payment).param("paid", paid).update();
    }

    private JsonNode sales(String query) {
        Result result = send(asAdmin(get("/api/v1/admin/sales" + query)));
        assertEquals(200, result.status(), result.body());
        return result.json();
    }

    private static List<String> daily(JsonNode sales) {
        List<String> days = new ArrayList<>();
        sales.get("daily").forEach(day -> days.add(day.get("date").asString() + " " + day.get("revenue").asString()
                + " " + day.get("orders").asInt()));
        return days;
    }
}

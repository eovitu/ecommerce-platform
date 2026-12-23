package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class AdminUserHttpTest extends HttpTestBase {

    private static final String USERS = "/api/v1/admin/users";

    @Test
    void anonymousAndCommonUsersAreRefused() throws Exception {
        assertEquals(401, send("GET", USERS, null).statusCode());

        HttpResponse<String> response = list(signIn(insertUser()).accessToken(), "");

        assertEquals(403, response.statusCode());
        assertEquals("FORBIDDEN", code(response));
    }

    @Test
    void listsNewestFirstWithoutSecrets() throws Exception {
        Account admin = insertUser("ADMIN");
        String token = signIn(admin).accessToken();
        UUID older = insert("Ana Souza", "ana@example.com", "2020-01-02T00:00:00Z");
        UUID oldest = insert("Bruno Lima", "bruno@example.com", "2020-01-01T00:00:00Z");

        HttpResponse<String> response = list(token, "");

        assertEquals(200, response.statusCode(), response.body());
        assertEquals(List.of(admin.id(), older, oldest), ids(response));
        JsonNode ana = body(response).get("items").get(1);
        assertEquals("Ana Souza", ana.get("name").asString());
        assertEquals("ana@example.com", ana.get("email").asString());
        assertEquals("USER", ana.get("roles").get(0).asString());
        assertEquals("2020-01-02T00:00:00Z", ana.get("createdAt").asString());
        assertEquals(5, ana.size(), ana.toString());
        assertTrue(body(response).get("nextCursor").isNull());
    }

    @Test
    void searchesNameAndEmailIgnoringCaseWithWildcardsAsText() throws Exception {
        String token = signIn(insertUser("ADMIN")).accessToken();
        UUID ana = insert("Ana Souza", "ana@loja.test", "2020-01-03T00:00:00Z");
        UUID percent = insert("Cem % certo", "x_y@loja.test", "2020-01-02T00:00:00Z");
        UUID other = insert("Bruno Lima", "xzy@loja.test", "2020-01-01T00:00:00Z");

        assertEquals(List.of(ana), ids(list(token, "?q=" + encoded("aNa sOu"))));
        assertEquals(List.of(ana, percent, other), ids(list(token, "?q=LOJA.TEST")));
        assertEquals(List.of(percent), ids(list(token, "?q=" + encoded("%"))));
        assertEquals(List.of(percent), ids(list(token, "?q=x_y")));
        assertEquals(List.of(), ids(list(token, "?q=" + encoded("\\"))));
    }

    @Test
    void pagesWithACursorEvenWhenDatesRepeat() throws Exception {
        String token = signIn(insertUser("ADMIN")).accessToken();
        for (int i = 0; i < 5; i++) {
            insert("Pessoa " + i, "p" + i + "@pagina.test", "2020-01-01T00:00:00.123456Z");
        }

        List<UUID> seen = new ArrayList<>();
        String query = "?q=pagina.test&limit=2";
        for (int page = 0; page < 3; page++) {
            HttpResponse<String> response = list(token, query);
            seen.addAll(ids(response));
            JsonNode next = body(response).get("nextCursor");
            assertEquals(page == 2, next.isNull());
            query = "?q=pagina.test&limit=2&cursor=" + (next.isNull() ? "" : next.asString());
        }

        assertEquals(5, seen.stream().distinct().count());
    }

    @Test
    void refusesInvalidParameters() throws Exception {
        String token = signIn(insertUser("ADMIN")).accessToken();

        for (String query : List.of("?limit=0", "?limit=101", "?cursor=abc", "?q=a%00b", "?q=" + "a".repeat(256))) {
            assertEquals(422, list(token, query).statusCode(), query);
        }
    }

    @Test
    void internalHealthListsTheDependencies() throws Exception {
        HttpResponse<String> response = send("GET", "/actuator/health/platform", null);

        assertEquals(200, response.statusCode(), response.body());
        assertEquals("UP", body(response).get("components").get("db").get("status").asString());
    }

    private HttpResponse<String> list(String token, String query) throws Exception {
        return send("GET", USERS + query, null, "Authorization", bearer(token));
    }

    private List<UUID> ids(HttpResponse<String> response) {
        assertEquals(200, response.statusCode(), response.body());
        return body(response).get("items").values().stream()
                .map(item -> UUID.fromString(item.get("id").asString())).toList();
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private UUID insert(String name, String email, String createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id, name, email, password_hash, role, created_at) "
                + "VALUES (?, ?, ?, 'x', 'USER', CAST(? AS timestamptz))", id, name, email, createdAt);
        return id;
    }
}

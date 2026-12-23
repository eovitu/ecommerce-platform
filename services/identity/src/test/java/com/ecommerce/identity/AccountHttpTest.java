package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountHttpTest extends HttpTestBase {

    @Test
    void registersWithANormalizedEmailAndRejectsTheSameAddressAgain() throws Exception {
        var created = register("Maria Silva", "  Maria@Example.COM ", PASSWORD, "11987654321");

        assertEquals(201, created.statusCode(), created.body());
        var body = body(created);
        assertEquals("maria@example.com", body.get("email").asString());
        assertEquals("Maria Silva", body.get("name").asString());
        assertEquals("11987654321", body.get("phone").asString());
        UUID.fromString(body.get("id").asString());
        assertFalse(created.body().contains("password"));
        assertEquals(1, count("SELECT count(*) FROM users WHERE role = 'USER' AND active"));
        assertEquals(200, login("MARIA@example.com", PASSWORD).statusCode());

        var duplicate = register("Outra Maria", "maria@example.com", PASSWORD, null);
        assertEquals(409, duplicate.statusCode());
        assertEquals("EMAIL_ALREADY_REGISTERED", code(duplicate));
    }

    @Test
    void rejectsInvalidRegistrations() throws Exception {
        for (var response : new java.net.http.HttpResponse[] {
                register("R2 D2", "a@example.com", PASSWORD, null),
                register("Maria\\nSilva", "a@example.com", PASSWORD, null),
                register("×××", "a@example.com", PASSWORD, null),
                register("Al", "a@example.com", PASSWORD, null),
                register("Maria Silva", "not-an-email", PASSWORD, null),
                register("Maria Silva", "a@example.com", "semmaiuscula@1", null),
                register("Maria Silva", "a@example.com", "A1!" + "é".repeat(35), null),
                register("Maria Silva", "a@example.com", PASSWORD, "123")}) {
            assertEquals(422, response.statusCode(), String.valueOf(response.body()));
        }
        assertEquals(400, send("POST", "/api/v1/auth/register", "{").statusCode());
        assertEquals(0, count("SELECT count(*) FROM users"));
    }

    @Test
    void readsAndUpdatesTheOwnProfile() throws Exception {
        Account account = insertUser();
        String token = signIn(account).accessToken();

        var updated = send("PUT", "/api/v1/users/me", "{\"name\":\"João Souza\",\"phone\":\"1133334444\","
                + "\"email\":\"other@example.com\",\"role\":\"ADMIN\"}", "Authorization", bearer(token));

        assertEquals(200, updated.statusCode(), updated.body());
        var body = body(me(token));
        assertEquals("João Souza", body.get("name").asString());
        assertEquals("1133334444", body.get("phone").asString());
        assertEquals(account.email(), body.get("email").asString());
        assertEquals(1, count("SELECT count(*) FROM users WHERE role = 'USER' AND updated_at > created_at"));

        assertEquals(422, send("PUT", "/api/v1/users/me", "{\"name\":\"\"}",
                "Authorization", bearer(token)).statusCode());
        assertEquals(401, send("GET", "/api/v1/users/me", null).statusCode());
    }

    @Test
    void healthAndDocsArePublic() throws Exception {
        assertEquals(200, send("GET", "/actuator/health/readiness", null).statusCode());
        assertEquals(200, send("GET", "/actuator/health/liveness", null).statusCode());
        assertEquals(200, send("GET", "/v3/api-docs", null).statusCode());
    }

    private java.net.http.HttpResponse<String> register(String name, String email, String password, String phone)
            throws Exception {
        return send("POST", "/api/v1/auth/register", "{\"name\":\"" + name + "\",\"email\":\"" + email
                + "\",\"password\":\"" + password + "\",\"phone\":" + (phone == null ? "null" : "\"" + phone + "\"")
                + "}");
    }
}

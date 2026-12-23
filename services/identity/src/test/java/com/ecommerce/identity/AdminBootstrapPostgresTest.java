package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validator;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"ADMIN_EMAIL=admin@example.com", "ADMIN_PASSWORD=Admin@Test123"})
class AdminBootstrapPostgresTest extends HttpTestBase {

    @Autowired
    AccountBootstrap accountBootstrap;
    @Autowired
    UserStore users;
    @Autowired
    Validator validator;

    @Test
    void createsOneAdminEvenWhenRunTwice() {
        accountBootstrap.run(null);
        accountBootstrap.run(null);

        assertEquals(1, count("SELECT count(*) FROM users WHERE role = 'ADMIN'"));
        assertEquals(1, count("SELECT count(*) FROM users"));
        String hash = jdbc.queryForObject("SELECT password_hash FROM users", String.class);
        assertTrue(encoder.matches("Admin@Test123", hash));
    }

    @Test
    void neverPromotesAnExistingAccount() {
        jdbc.update("INSERT INTO users(id, name, email, password_hash, role) "
                + "VALUES (?, 'Cliente', 'admin@example.com', 'hash', 'USER')", UUID.randomUUID());

        accountBootstrap.run(null);

        assertEquals(0, count("SELECT count(*) FROM users WHERE role = 'ADMIN'"));
        assertEquals("hash", jdbc.queryForObject("SELECT password_hash FROM users", String.class));
    }

    @Test
    void doesNothingWithoutBothVariablesAndRejectsWeakPassword() {
        bootstrap("other@example.com", "", "", "").run(null);
        bootstrap("", "Admin@Test123", "", "").run(null);
        assertThrows(IllegalStateException.class,
                () -> bootstrap("other@example.com", "weak", "", "").run(null));
        bootstrap("", "", "demo@example.com", "").run(null);
        assertThrows(IllegalStateException.class,
                () -> bootstrap("", "", "demo@example.com", "weak").run(null));

        assertEquals(0, count("SELECT count(*) FROM users"));
    }

    @Test
    void createsTheDemoUserOnceAndNeverChangesIt() {
        bootstrap("", "", " Demo@Example.com ", PASSWORD).run(null);
        bootstrap("", "", "demo@example.com", NEW_PASSWORD).run(null);

        assertEquals(1, count("SELECT count(*) FROM users"));
        assertEquals(1, count("SELECT count(*) FROM users WHERE role = 'USER' AND email = 'demo@example.com'"));
        assertTrue(encoder.matches(PASSWORD, jdbc.queryForObject("SELECT password_hash FROM users", String.class)));
    }

    private AccountBootstrap bootstrap(String adminEmail, String adminPassword, String demoEmail,
            String demoPassword) {
        return new AccountBootstrap(users, passwords, validator, adminEmail, adminPassword, demoEmail, demoPassword);
    }

    @Autowired
    PasswordHasher passwords;
}

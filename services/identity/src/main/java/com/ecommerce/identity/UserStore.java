package com.ecommerce.identity;

import com.ecommerce.platform.web.Cursor;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class UserStore {

    private static final String SELECT =
            "SELECT id, name, email, password_hash, role, phone, active FROM users ";

    private final JdbcClient jdbc;

    UserStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void insert(User user) {
        jdbc.sql("INSERT INTO users(id, name, email, password_hash, role, phone) VALUES (?, ?, ?, ?, ?, ?)")
                .params(user.id(), user.name(), user.email(), user.passwordHash(), user.role().name(), user.phone())
                .update();
    }

    Optional<User> findById(UUID id) {
        return jdbc.sql(SELECT + "WHERE id = ?").param(id).query(UserStore::map).optional();
    }

    Optional<User> findByEmail(String email) {
        return jdbc.sql(SELECT + "WHERE email = ?").param(email).query(UserStore::map).optional();
    }

    Optional<User> lock(UUID id) {
        return jdbc.sql(SELECT + "WHERE id = ? FOR UPDATE").param(id).query(UserStore::map).optional();
    }

    /** Mais novos primeiro. O texto procurado vale como está: % e _ não são curingas. */
    List<AdminUserController.AdminUser> page(String text, Cursor after, int rows) {
        StringBuilder sql = new StringBuilder("SELECT id, name, email, role, created_at FROM users WHERE true");
        Map<String, Object> params = new HashMap<>();
        params.put("rows", rows);
        if (text != null && !text.isBlank()) {
            sql.append(" AND (name ILIKE :pattern OR email ILIKE :pattern)");
            params.put("pattern", "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        if (after != null) {
            sql.append(" AND (created_at, id) < (:at, :id)");
            params.put("at", after.at().atOffset(ZoneOffset.UTC));
            params.put("id", after.id());
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT :rows");
        return jdbc.sql(sql.toString()).params(params).query((row, number) -> new AdminUserController.AdminUser(
                row.getObject("id", UUID.class), row.getString("name"), row.getString("email"),
                List.of(row.getString("role")), row.getObject("created_at", OffsetDateTime.class).toInstant())).list();
    }

    boolean adminExists() {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE role = 'ADMIN')").query(Boolean.class).single();
    }

    void updateProfile(UUID id, String name, String phone) {
        jdbc.sql("UPDATE users SET name = ?, phone = ?, updated_at = clock_timestamp() WHERE id = ?")
                .params(name, phone, id)
                .update();
    }

    void updatePassword(UUID id, String passwordHash) {
        jdbc.sql("UPDATE users SET password_hash = ?, updated_at = clock_timestamp() WHERE id = ?")
                .params(passwordHash, id)
                .update();
    }

    private static User map(ResultSet row, int number) throws SQLException {
        return new User(row.getObject("id", UUID.class), row.getString("name"), row.getString("email"),
                row.getString("password_hash"), User.Role.valueOf(row.getString("role")), row.getString("phone"),
                row.getBoolean("active"));
    }
}

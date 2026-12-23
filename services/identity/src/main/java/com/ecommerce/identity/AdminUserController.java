package com.ecommerce.identity;

import com.ecommerce.platform.web.Cursor;
import com.ecommerce.platform.web.CursorPage;
import com.ecommerce.platform.web.PageLimit;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
class AdminUserController {

    record AdminUser(UUID id, String name, String email, List<String> roles, Instant createdAt) {
    }

    private final UserStore users;

    AdminUserController(UserStore users) {
        this.users = users;
    }

    @GetMapping
    CursorPage<AdminUser> list(
            // Sem caracteres de controle: o PostgreSQL recusa o nulo e a resposta seria um 503.
            @RequestParam(required = false) @Size(max = 255) @Pattern(regexp = "\\P{Cntrl}*") String q,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        int size = PageLimit.of(limit);
        return CursorPage.of(users.page(q, Cursor.decode(cursor), size + 1), size,
                user -> new Cursor(user.createdAt(), user.id()), user -> user);
    }
}

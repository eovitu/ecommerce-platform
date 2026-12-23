package com.ecommerce.platform.web;

import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

public record CurrentUser(UUID id, String name, boolean admin) {

    public static CurrentUser from(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return new CurrentUser(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("name"),
                roles != null && roles.contains("ADMIN"));
    }
}

package com.ecommerce.gateway;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/** Os serviços e os caminhos que cada um atende. O que não está aqui é 404. */
enum Backend {
    IDENTITY("/api/v1/auth/**", "/api/v1/users/**", "/api/v1/admin/users/**"),
    CATALOG("/api/v1/products/**", "/api/v1/categories/**", "/api/v1/media/**", "/api/v1/reviews/**",
            "/api/v1/admin/products/**", "/api/v1/admin/categories/**"),
    ORDER("/api/v1/orders/**", "/api/v1/stock/**", "/api/v1/admin/orders/**", "/api/v1/admin/stock/**",
            "/api/v1/admin/sales/**"),
    SEARCH("/api/v1/search/**", "/api/v1/admin/search/**");

    private final List<String> paths;

    Backend(String... paths) {
        this.paths = List.of(paths);
    }

    List<String> paths() {
        return paths;
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    URI url(EdgeProperties.Services services) {
        return switch (this) {
            case IDENTITY -> services.identityUrl();
            case CATALOG -> services.catalogUrl();
            case ORDER -> services.orderUrl();
            case SEARCH -> services.searchUrl();
        };
    }
}

package com.ecommerce.identity;

import java.time.Duration;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

@Component
class RefreshCookie {

    static final String NAME = "refresh_token";

    private final boolean secure;

    RefreshCookie(IdentityProperties properties) {
        this.secure = properties.cookie().secure();
    }

    String of(String value, Duration lifetime) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(lifetime)
                .build()
                .toString();
    }

    String cleared() {
        return of("", Duration.ZERO);
    }
}

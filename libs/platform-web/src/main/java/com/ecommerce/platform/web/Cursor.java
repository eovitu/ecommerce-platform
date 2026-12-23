package com.ecommerce.platform.web;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public record Cursor(Instant at, UUID id) {

    public String encode() {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((at + "|" + id).getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String value) {
        if (value == null) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split("\\|", 2);
            Instant at = Instant.parse(parts[0]);
            if (at.isBefore(Instant.EPOCH) || at.isAfter(Instant.parse("9999-01-01T00:00:00Z"))) {
                throw new IllegalArgumentException("out of range");
            }
            return new Cursor(at, UUID.fromString(parts[1]));
        } catch (RuntimeException exception) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_CURSOR", "Paginação inválida",
                    "O cursor informado não é válido.");
        }
    }
}

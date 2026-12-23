package com.ecommerce.order;

import com.ecommerce.platform.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Cursor de listas ordenadas por nome e id; o Cursor comum é por data. */
record NameCursor(String name, UUID id) {

    String encode() {
        // O id vem primeiro porque o nome pode ter qualquer caractere.
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((id + "|" + name).getBytes(StandardCharsets.UTF_8));
    }

    static NameCursor decode(String value) {
        if (value == null) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split("\\|", 2);
            if (parts.length < 2 || parts[1].indexOf(0) >= 0) {
                throw new IllegalArgumentException("malformed");
            }
            return new NameCursor(parts[1], UUID.fromString(parts[0]));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_CURSOR", "Paginação inválida",
                    "O cursor informado não é válido.");
        }
    }
}

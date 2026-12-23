package com.ecommerce.platform.web;

import org.springframework.http.HttpStatus;

public final class PageLimit {

    public static final int DEFAULT = 20;
    private static final int MAX = 100;

    private PageLimit() {
    }

    public static int of(Integer requested) {
        if (requested == null) {
            return DEFAULT;
        }
        if (requested < 1 || requested > MAX) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_LIMIT", "Paginação inválida",
                    "O limite deve ficar entre 1 e " + MAX + ".");
        }
        return requested;
    }
}

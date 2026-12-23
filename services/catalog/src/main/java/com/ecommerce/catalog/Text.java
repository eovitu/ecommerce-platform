package com.ecommerce.catalog;

final class Text {

    // O PostgreSQL recusa o caractere nulo, e sem esta regra o erro viraria 503.
    static final String NO_NUL = "[^\\x00]*";
    static final String NUL_MESSAGE = "O texto tem um caractere inválido.";

    private Text() {
    }

    static String strip(String value) {
        return value == null ? null : value.strip();
    }
}

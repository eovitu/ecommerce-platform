package com.ecommerce.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CursorTest {

    @Test
    void survivesARoundTripWithoutLosingMicroseconds() {
        Cursor cursor = new Cursor(Instant.parse("2026-12-22T18:00:00.123456Z"), UUID.randomUUID());
        assertThat(Cursor.decode(cursor.encode())).isEqualTo(cursor);
        assertThat(Cursor.decode(null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "%%%", "abc", "MjAyNi0xMi0yMnww"})
    void malformedCursorIsAClientError(String value) {
        assertInvalid(value);
    }

    @Test
    void instantTheDatabaseCannotStoreIsAClientError() {
        assertInvalid(Base64.getUrlEncoder().encodeToString(
                ("+1000000000-12-31T23:59:59Z|" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void extraRowOnlySignalsAnotherPage() {
        Instant now = Instant.now();
        List<Cursor> rows = List.of(new Cursor(now, UUID.randomUUID()), new Cursor(now, UUID.randomUUID()));
        CursorPage<Cursor> first = CursorPage.of(rows, 1, row -> row, row -> row);
        assertThat(first.items()).containsExactly(rows.getFirst());
        assertThat(first.nextCursor()).isEqualTo(rows.getFirst().encode());
        assertThat(CursorPage.of(rows, 2, row -> row, row -> row).nextCursor()).isNull();
    }

    private static void assertInvalid(String value) {
        assertThatThrownBy(() -> Cursor.decode(value)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.code()).isEqualTo("INVALID_CURSOR"));
    }
}

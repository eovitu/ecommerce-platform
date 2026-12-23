package com.ecommerce.platform.web;

import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

public record CursorPage<T>(List<T> items, @Nullable String nextCursor) {

    /** Recebe até limit + 1 linhas; a linha extra só indica que há outra página. */
    public static <R, T> CursorPage<T> of(List<R> rows, int limit, Function<R, Cursor> cursor, Function<R, T> mapper) {
        boolean more = rows.size() > limit;
        List<R> page = more ? rows.subList(0, limit) : rows;
        String next = more ? cursor.apply(page.getLast()).encode() : null;
        return new CursorPage<>(page.stream().map(mapper).toList(), next);
    }
}

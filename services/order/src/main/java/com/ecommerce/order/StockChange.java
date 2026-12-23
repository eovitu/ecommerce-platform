package com.ecommerce.order;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/** Uma linha de estoque recém-alterada, lida no RETURNING da própria instrução que a alterou. */
record StockChange(UUID productId, long version, boolean wasAvailable, boolean available) {

    static StockChange from(ResultSet rs, int row) throws SQLException {
        return new StockChange(rs.getObject("product_id", UUID.class), rs.getLong("version"),
                rs.getBoolean("was_available"), rs.getBoolean("available"));
    }

    boolean crossedZero() {
        return wasAvailable != available;
    }
}

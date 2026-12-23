package com.ecommerce.catalog;

import java.math.BigDecimal;

public record Rating(BigDecimal average, long count) {
}

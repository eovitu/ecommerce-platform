package com.ecommerce.catalog;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Respostas dos endpoints de avaliação. */
final class Reviews {

    private Reviews() {
    }

    record Review(UUID id, int rating, String author, String title, String body, Instant createdAt) {
    }

    record RatingCount(int rating, long count) {
    }

    record ProductReviews(@Nullable BigDecimal average, long count, List<RatingCount> distribution,
            List<Review> items, @Nullable String nextCursor) {
    }

    record ReviewedProduct(UUID id, String name, @Nullable Image image) {
    }

    record FeaturedReview(UUID id, int rating, String author, String title, String body, Instant createdAt,
            ReviewedProduct product) {
    }

    record FeaturedReviews(List<FeaturedReview> items) {
    }
}

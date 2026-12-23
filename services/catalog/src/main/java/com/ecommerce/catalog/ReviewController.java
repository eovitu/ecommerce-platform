package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import com.ecommerce.platform.web.Cursor;
import com.ecommerce.platform.web.CursorPage;
import com.ecommerce.platform.web.PageLimit;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class ReviewController {

    private static final int FEATURED_DEFAULT = 6;
    private static final int FEATURED_MAX = 12;

    private final ReviewRepository reviews;
    private final ProductService products;

    ReviewController(ReviewRepository reviews, ProductService products) {
        this.reviews = reviews;
        this.products = products;
    }

    @GetMapping("/products/{id}/reviews")
    @Transactional(readOnly = true)
    public Reviews.ProductReviews ofProduct(@PathVariable UUID id, @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        products.requireActive(id);
        int size = PageLimit.of(limit);
        CursorPage<Reviews.Review> page = CursorPage.of(reviews.page(id, Cursor.decode(cursor), size), size,
                review -> new Cursor(review.createdAt(), review.id()), review -> review);
        Map<Integer, Long> counts = reviews.countsByRating(id);
        long count = counts.values().stream().mapToLong(Long::longValue).sum();
        long sum = counts.entrySet().stream().mapToLong(entry -> entry.getKey() * entry.getValue()).sum();
        BigDecimal average = count == 0 ? null
                : BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
        List<Reviews.RatingCount> distribution = IntStream.iterate(5, rating -> rating >= 1, rating -> rating - 1)
                .mapToObj(rating -> new Reviews.RatingCount(rating, counts.getOrDefault(rating, 0L)))
                .toList();
        return new Reviews.ProductReviews(average, count, distribution, page.items(), page.nextCursor());
    }

    @GetMapping("/reviews/featured")
    Reviews.FeaturedReviews featured(@RequestParam(required = false) Integer limit) {
        int size = limit == null ? FEATURED_DEFAULT : limit;
        if (size < 1 || size > FEATURED_MAX) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_LIMIT", "Paginação inválida",
                    "O limite deve ficar entre 1 e " + FEATURED_MAX + ".");
        }
        return new Reviews.FeaturedReviews(reviews.featured(size));
    }
}

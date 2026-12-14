package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A PUBLISHED review as the formula sees it (appendix D "Đầu vào").
 */
public record WeightedReview(StarRating stars, BigDecimal cFactor, Instant publishedAt) {

	public static WeightedReview of(int stars, BigDecimal cFactor, Instant publishedAt) {
		return new WeightedReview(new StarRating(stars), cFactor, publishedAt);
	}

}

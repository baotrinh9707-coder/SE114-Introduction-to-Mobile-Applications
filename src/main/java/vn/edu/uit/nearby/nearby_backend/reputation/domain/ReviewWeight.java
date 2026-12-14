package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

/**
 * FR-RP-06: w = 0.5^(age / half-life) × c, the age measured from publication in days with
 * fractions (reading S5). A publication after {@code asOf} counts as age 0.
 */
public final class ReviewWeight {

	private static final double SECONDS_PER_DAY = 86_400;

	private ReviewWeight() {
	}

	public static double of(Instant publishedAt, Instant asOf, Duration halfLife, BigDecimal cFactor) {
		double ageDays = Math.max(0, Duration.between(publishedAt, asOf).toSeconds() / SECONDS_PER_DAY);
		double halfLifeDays = halfLife.toSeconds() / SECONDS_PER_DAY;
		return Math.pow(0.5, ageDays / halfLifeDays) * cFactor.doubleValue();
	}

}

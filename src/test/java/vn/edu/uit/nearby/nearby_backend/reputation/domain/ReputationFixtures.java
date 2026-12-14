package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * The seeded {@code tab:params} values and review builders for the domain tests.
 */
public final class ReputationFixtures {

	public static final Instant NOW = Instant.parse("2026-12-01T03:00:00Z");

	public static final ReputationRules SRS_RULES = new ReputationRules(BigDecimal.valueOf(50), 3, Duration.ofDays(90),
			5, 2, TierThresholds.SRS_DEFAULTS);

	public static final CFactorRules SRS_C_FACTORS = new CFactorRules(new BigDecimal("1.2"), new BigDecimal("0.8"),
			new BigDecimal("0.5"), Duration.ofDays(30));

	public static final ReviewTimings SRS_TIMINGS = new ReviewTimings(Duration.ofDays(14), Duration.ofDays(3));

	private ReputationFixtures() {
	}

	public static List<WeightedReview> fiveStars(int count, Duration age) {
		return Collections.nCopies(count, WeightedReview.of(5, BigDecimal.ONE, NOW.minus(age)));
	}

	public static List<WeightedReview> fiveStarsToday(int count) {
		return fiveStars(count, Duration.ZERO);
	}

}

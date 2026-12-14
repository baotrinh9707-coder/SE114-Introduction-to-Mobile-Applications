package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

/**
 * The reputation score of SRS appendix D (FR-RP-06..08): a pure function of the published
 * reviews, the confirmed penalties, the completed trades and the instant, so the same
 * inputs always give the same result (ADR-06, FR-RP-09).
 *
 * <pre>
 * w = 0.5^(age/half-life) × c        r = (stars − 1)/4
 * S = (C·prior + Σw·r) / (C + Σw)    P = 5·reports + 2·(no-shows + late cancels)
 * R = clamp(100·S − P, 0, 100)
 * </pre>
 */
public final class ReputationCalculator {

	private static final BigDecimal MIN_SCORE = BigDecimal.ZERO;

	private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

	private static final int SCORE_SCALE = 2;

	private static final int BAYES_SCALE = 5;

	private static final int SUM_SCALE = 4;

	private ReputationCalculator() {
	}

	public static ReputationResult compute(List<WeightedReview> reviews, PenaltyCounts penalties, int completedTrades,
			Instant asOf, ReputationRules rules) {
		double weightSum = 0;
		double weightedRatingSum = 0;
		for (WeightedReview review : reviews) {
			double w = ReviewWeight.of(review.publishedAt(), asOf, rules.halfLife(), review.cFactor());
			weightSum += w;
			weightedRatingSum += w * review.stars().normalised();
		}
		double c = rules.priorWeight();
		double s = (c * rules.priorMean() + weightedRatingSum) / (c + weightSum);
		int p = penalties.points(rules.penaltyReport(), rules.penaltyNoShow());
		BigDecimal score = clamp(BigDecimal.valueOf(100 * s - p).setScale(SCORE_SCALE, RoundingMode.HALF_UP));
		ReputationTier tier = ReputationTier.of(score, reviews.size(), completedTrades, rules.tiers());
		return new ReputationResult(scaled(s, BAYES_SCALE), scaled(weightSum, SUM_SCALE),
				scaled(weightedRatingSum, SUM_SCALE), BigDecimal.valueOf(p).setScale(SCORE_SCALE), score, tier,
				reviews.size(), completedTrades, penalties);
	}

	private static BigDecimal clamp(BigDecimal score) {
		return score.max(MIN_SCORE.setScale(SCORE_SCALE)).min(MAX_SCORE.setScale(SCORE_SCALE));
	}

	private static BigDecimal scaled(double value, int scale) {
		return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
	}

}

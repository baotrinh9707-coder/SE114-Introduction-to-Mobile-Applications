package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * One computation, with every input appendix D asks to store for reproduction.
 *
 * @param score R at scale 2 HALF_UP, as {@code reputation_snapshots.score} (reading S6)
 */
public record ReputationResult(BigDecimal bayesS, BigDecimal weightSum, BigDecimal weightedRatingSum,
		BigDecimal penalty, BigDecimal score, ReputationTier tier, int publishedReviewCount, int completedTradeCount,
		PenaltyCounts penalties) {

	private static final int DISPLAY_SCALE = 1;

	/**
	 * Appendix D "hiển thị một chữ số thập phân".
	 */
	public BigDecimal displayScore() {
		return score.setScale(DISPLAY_SCALE, RoundingMode.HALF_UP);
	}

	/**
	 * The values a user sees and listing copies; a nightly run without such a change
	 * writes nothing (reputation plan D8).
	 */
	public boolean hasSameOutcomeAs(ReputationResult other) {
		return score.compareTo(other.score) == 0 && tier == other.tier
				&& publishedReviewCount == other.publishedReviewCount
				&& completedTradeCount == other.completedTradeCount && penalties.equals(other.penalties);
	}

}

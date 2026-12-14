package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;

/**
 * FR-RP-08 tiers, derived from the score (no user transition, {@code tab:sm-*} note).
 */
public enum ReputationTier {

	NEW, CAUTION, STANDARD, TRUSTED, HIGHLY_TRUSTED;

	/**
	 * Appendix D order: NEW below the review minimum, else CAUTION below the caution
	 * threshold, else HIGHLY_TRUSTED with the score and the trade minimum, else TRUSTED,
	 * else STANDARD.
	 * @param score the stored score (reading S6: the tier uses the stored value)
	 */
	public static ReputationTier of(BigDecimal score, int publishedReviews, int completedTrades,
			TierThresholds thresholds) {
		if (publishedReviews < thresholds.newMinReviews()) {
			return NEW;
		}
		if (score.compareTo(thresholds.caution()) < 0) {
			return CAUTION;
		}
		if (score.compareTo(thresholds.highlyTrusted()) >= 0
				&& completedTrades >= thresholds.highlyTrustedMinTrades()) {
			return HIGHLY_TRUSTED;
		}
		if (score.compareTo(thresholds.trusted()) >= 0) {
			return TRUSTED;
		}
		return STANDARD;
	}

}

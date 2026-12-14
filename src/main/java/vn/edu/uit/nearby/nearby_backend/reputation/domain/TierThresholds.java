package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;

/**
 * FR-RP-08 thresholds: {@code reputation.tier_caution}, {@code tier_trusted},
 * {@code tier_highly}, {@code highly_trusted_min_trades}, {@code new_min_reviews}
 * (reading S1: one {@code tab:params} row, three keys).
 */
public record TierThresholds(BigDecimal caution, BigDecimal trusted, BigDecimal highlyTrusted,
		int highlyTrustedMinTrades, int newMinReviews) {

	public static final TierThresholds SRS_DEFAULTS = new TierThresholds(BigDecimal.valueOf(40), BigDecimal.valueOf(70),
			BigDecimal.valueOf(85), 10, 3);

}

package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.math.BigDecimal;
import java.time.Duration;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.CFactorRules;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationRules;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewTimings;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TierThresholds;

/**
 * Typed access to the review and reputation keys of {@code tab:params} (seeded by V19).
 * Read on every call so a changed value applies without a restart.
 */
@Component
public class ReputationParameters {

	private static final String WINDOW_DAYS = "review.window_days";

	private static final String PUBLISH_DELAY_DAYS = "review.publish_delay_days";

	private static final String BASELINE_SCORE = "reputation.baseline_score";

	private static final String PRIOR_WEIGHT_C = "reputation.prior_weight_c";

	private static final String HALF_LIFE_DAYS = "reputation.half_life_days";

	private static final String C_GPS_CONFIRMED = "reputation.c_gps_confirmed";

	private static final String C_AUTO_CONFIRMED = "reputation.c_auto_confirmed";

	private static final String C_SAME_PAIR = "reputation.c_same_pair";

	private static final String SAME_PAIR_WINDOW_DAYS = "reputation.same_pair_window_days";

	private static final String PENALTY_REPORT = "reputation.penalty_report";

	private static final String PENALTY_NOSHOW = "reputation.penalty_noshow";

	private static final String TIER_TRUSTED = "reputation.tier_trusted";

	private static final String TIER_HIGHLY = "reputation.tier_highly";

	private static final String TIER_CAUTION = "reputation.tier_caution";

	private static final String HIGHLY_TRUSTED_MIN_TRADES = "reputation.highly_trusted_min_trades";

	private static final String NEW_MIN_REVIEWS = "reputation.new_min_reviews";

	private static final String DISPUTE_WINDOW_DAYS = "dispute.window_days";

	private final AppParameters parameters;

	ReputationParameters(AppParameters parameters) {
		this.parameters = parameters;
	}

	public ReviewTimings reviewTimings() {
		return new ReviewTimings(days(WINDOW_DAYS), days(PUBLISH_DELAY_DAYS));
	}

	public ReputationRules rules() {
		TierThresholds tiers = new TierThresholds(decimal(TIER_CAUTION), decimal(TIER_TRUSTED), decimal(TIER_HIGHLY),
				parameters.getInt(HIGHLY_TRUSTED_MIN_TRADES), parameters.getInt(NEW_MIN_REVIEWS));
		return new ReputationRules(baselineScore(), parameters.getDouble(PRIOR_WEIGHT_C), days(HALF_LIFE_DAYS),
				parameters.getInt(PENALTY_REPORT), parameters.getInt(PENALTY_NOSHOW), tiers);
	}

	public CFactorRules cFactorRules() {
		return new CFactorRules(decimal(C_GPS_CONFIRMED), decimal(C_AUTO_CONFIRMED), decimal(C_SAME_PAIR),
				days(SAME_PAIR_WINDOW_DAYS));
	}

	public BigDecimal baselineScore() {
		return decimal(BASELINE_SCORE).setScale(2);
	}

	/**
	 * {@code dispute.window_days} (FR-MD-07): a late cancellation counts after it (D3).
	 */
	public Duration disputeWindow() {
		return days(DISPUTE_WINDOW_DAYS);
	}

	private Duration days(String key) {
		return Duration.ofDays(parameters.getInt(key));
	}

	private BigDecimal decimal(String key) {
		return new BigDecimal(parameters.get(key).trim());
	}

}

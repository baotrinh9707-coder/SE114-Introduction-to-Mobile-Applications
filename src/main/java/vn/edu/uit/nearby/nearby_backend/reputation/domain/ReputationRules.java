package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * The constants of the reputation formula (SRS appendix D, {@code tab:params}).
 *
 * @param baselineScore {@code reputation.baseline_score}; the prior mean is baseline/100,
 * which is the 0.5 of FR-RP-07 at the seeded 50
 * @param priorWeight {@code reputation.prior_weight_c}, C
 * @param halfLife {@code reputation.half_life_days}
 * @param penaltyReport {@code reputation.penalty_report}
 * @param penaltyNoShow {@code reputation.penalty_noshow}, also per late cancellation
 */
public record ReputationRules(BigDecimal baselineScore, double priorWeight, Duration halfLife, int penaltyReport,
		int penaltyNoShow, TierThresholds tiers) {

	public ReputationRules {
		if (priorWeight <= 0 || halfLife.isNegative() || halfLife.isZero()) {
			throw new IllegalArgumentException("Prior weight and half-life must be positive");
		}
	}

	double priorMean() {
		return baselineScore.doubleValue() / 100;
	}

}

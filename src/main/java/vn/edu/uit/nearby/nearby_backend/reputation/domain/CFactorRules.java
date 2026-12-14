package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

/**
 * FR-RP-06 confidence factor c: 1.0 times each factor whose condition holds
 * ({@code reputation.c_gps_confirmed}, {@code c_auto_confirmed}, {@code c_same_pair},
 * {@code same_pair_window_days}).
 */
public record CFactorRules(BigDecimal gpsConfirmed, BigDecimal autoConfirmed, BigDecimal samePair,
		Duration samePairWindow) {

	private static final int C_FACTOR_SCALE = 3;

	/**
	 * @return the product, scale 3 as {@code reviews.c_factor} numeric(4,3)
	 */
	public BigDecimal factorFor(boolean isGpsConfirmed, boolean isAutoConfirmed, boolean isSamePair) {
		BigDecimal c = BigDecimal.ONE;
		if (isGpsConfirmed) {
			c = c.multiply(gpsConfirmed);
		}
		if (isAutoConfirmed) {
			c = c.multiply(autoConfirmed);
		}
		if (isSamePair) {
			c = c.multiply(samePair);
		}
		return c.setScale(C_FACTOR_SCALE, RoundingMode.HALF_UP);
	}

}

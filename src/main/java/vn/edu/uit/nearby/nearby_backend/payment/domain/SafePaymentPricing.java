package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Objects;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * Safe Payment fee and limits (FR-PM-04, FR-PM-12): the buyer pays price + round(price ×
 * {@code payment.safe_fee_rate}) in whole VND, rounded half up (plan PD-7), for prices
 * from {@code payment.safe_min_vnd} to {@code payment.safe_max_vnd}.
 */
public record SafePaymentPricing(BigDecimal feeRate, long minVnd, long maxVnd) {

	public SafePaymentPricing {
		Objects.requireNonNull(feeRate, "feeRate");
		if (feeRate.signum() < 0 || minVnd <= 0 || maxVnd < minVnd) {
			throw new IllegalArgumentException("Invalid Safe Payment parameters");
		}
	}

	public long feeFor(long priceVnd) {
		return BigDecimal.valueOf(priceVnd).multiply(feeRate).setScale(0, RoundingMode.HALF_UP).longValueExact();
	}

	public long totalFor(long priceVnd) {
		return priceVnd + feeFor(priceVnd);
	}

	public boolean allows(long priceVnd) {
		return priceVnd >= minVnd && priceVnd <= maxVnd;
	}

	/**
	 * @throws UnprocessableRequestException {@code SAFE_PAYMENT_LIMIT} with
	 * {@code minVnd} and {@code maxVnd}
	 */
	public void requireAllowed(long priceVnd) {
		if (!allows(priceVnd)) {
			throw new UnprocessableRequestException(ErrorCodes.SAFE_PAYMENT_LIMIT,
					"Safe Payment is available for prices from " + minVnd + " to " + maxVnd + " VND.",
					Map.of("minVnd", minVnd, "maxVnd", maxVnd));
		}
	}

}

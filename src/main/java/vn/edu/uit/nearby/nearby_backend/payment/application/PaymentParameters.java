package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.math.BigDecimal;
import java.time.Duration;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.payment.domain.SafePaymentPricing;

/**
 * Typed access to the {@code payment.*} runtime parameters of {@code tab:params}, seeded
 * by V18.
 */
@Component
public class PaymentParameters {

	private static final String SAFE_FEE_RATE = "payment.safe_fee_rate";

	private static final String SAFE_MIN_VND = "payment.safe_min_vnd";

	private static final String SAFE_MAX_VND = "payment.safe_max_vnd";

	private static final String LINK_TTL_MINUTES = "payment.link_ttl_minutes";

	private static final String PAYOUT_LOCK_HOURS = "payment.payout_lock_hours_after_change";

	private static final String WEBHOOK_RETENTION_MONTHS = "payment.webhook_retention_months";

	private final AppParameters parameters;

	public PaymentParameters(AppParameters parameters) {
		this.parameters = parameters;
	}

	public SafePaymentPricing safePricing() {
		return new SafePaymentPricing(new BigDecimal(parameters.get(SAFE_FEE_RATE)),
				Long.parseLong(parameters.get(SAFE_MIN_VND)), Long.parseLong(parameters.get(SAFE_MAX_VND)));
	}

	public Duration linkTtl() {
		return Duration.ofMinutes(parameters.getInt(LINK_TTL_MINUTES));
	}

	public Duration payoutLockAfterChange() {
		return Duration.ofHours(parameters.getInt(PAYOUT_LOCK_HOURS));
	}

	public int webhookRetentionMonths() {
		return parameters.getInt(WEBHOOK_RETENTION_MONTHS);
	}

}

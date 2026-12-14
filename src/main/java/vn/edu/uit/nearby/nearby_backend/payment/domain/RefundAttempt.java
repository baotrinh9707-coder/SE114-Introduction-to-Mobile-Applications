package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * What the provider answered to one refund call or refund query.
 *
 * @param gatewayRefundId the provider's id of the refund, when it gave one
 * @param error the provider's code or message of a failure
 */
public record RefundAttempt(Outcome outcome, @Nullable String gatewayRefundId, @Nullable String error) {

	public RefundAttempt {
		Objects.requireNonNull(outcome, "outcome");
	}

	public static RefundAttempt done(@Nullable String gatewayRefundId) {
		return new RefundAttempt(Outcome.DONE, gatewayRefundId, null);
	}

	/**
	 * The provider accepted the refund and is still processing it (VNPAY 94): not a
	 * failed attempt (plan PD-8).
	 */
	public static RefundAttempt inProgress(@Nullable String gatewayRefundId) {
		return new RefundAttempt(Outcome.IN_PROGRESS, gatewayRefundId, null);
	}

	public static RefundAttempt failed(String error) {
		return new RefundAttempt(Outcome.FAILED, null, error);
	}

	public enum Outcome {

		DONE, IN_PROGRESS, FAILED

	}

}

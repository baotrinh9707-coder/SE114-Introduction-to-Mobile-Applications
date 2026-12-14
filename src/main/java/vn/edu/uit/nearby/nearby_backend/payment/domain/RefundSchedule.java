package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Refund retries with back-off (FR-PM-08 "back-off luỹ thừa", plan PD-8): six attempts,
 * at once, then after 1 minute, 5 minutes, 30 minutes, 2 hours and 6 hours. After the
 * sixth failure the refund is REFUND_FAILED for Finance.
 */
public final class RefundSchedule {

	static final List<Duration> DELAYS_AFTER_FAILURE = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
			Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(6));

	public static final int MAX_ATTEMPTS = DELAYS_AFTER_FAILURE.size() + 1;

	/**
	 * How long to wait before asking the provider again about a refund it is still
	 * processing; not a failed attempt.
	 */
	static final Duration IN_PROGRESS_RECHECK = Duration.ofMinutes(1);

	private RefundSchedule() {
	}

	/**
	 * @param failedAttempts attempts that failed so far, at least 1
	 * @return when to try again, empty when no attempt is left
	 */
	public static Optional<Instant> nextAttemptAfter(int failedAttempts, Instant failedAt) {
		if (failedAttempts < 1) {
			throw new IllegalArgumentException("failedAttempts must be at least 1");
		}
		if (failedAttempts >= MAX_ATTEMPTS) {
			return Optional.empty();
		}
		return Optional.of(failedAt.plus(DELAYS_AFTER_FAILURE.get(failedAttempts - 1)));
	}

}

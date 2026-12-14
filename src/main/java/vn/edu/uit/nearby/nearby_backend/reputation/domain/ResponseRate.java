package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * FR-ID-12 / FR-RP-10 response rate ("tin đầu tiên được trả lời trong 24 giờ trong 30
 * ngày"), stored as {@code user_trade_stats.response_rate numeric(5,4)} (0..1). Reading
 * S22: the 30 days end 24 hours before the run, so every counted first message had its
 * full 24 hours to be answered; no first message in the window means no rate ("—").
 */
public final class ResponseRate {

	public static final Duration ANSWER_WITHIN = Duration.ofHours(24);

	public static final Duration WINDOW = Duration.ofDays(30);

	private static final int SCALE = 4;

	private ResponseRate() {
	}

	/** Start (inclusive) of the first messages counted by a run at {@code now}. */
	public static Instant windowStart(Instant now) {
		return windowEnd(now).minus(WINDOW);
	}

	/** End (exclusive) of the first messages counted by a run at {@code now}. */
	public static Instant windowEnd(Instant now) {
		return now.minus(ANSWER_WITHIN);
	}

	/**
	 * @return answered / received with 4 decimals (half up), empty when nothing was
	 * received
	 * @throws IllegalArgumentException for negative counts or more answers than messages
	 */
	public static Optional<BigDecimal> of(int received, int answered) {
		if (received < 0 || answered < 0 || answered > received) {
			throw new IllegalArgumentException("received " + received + ", answered " + answered);
		}
		if (received == 0) {
			return Optional.empty();
		}
		return Optional
			.of(BigDecimal.valueOf(answered).divide(BigDecimal.valueOf(received), SCALE, RoundingMode.HALF_UP));
	}

}

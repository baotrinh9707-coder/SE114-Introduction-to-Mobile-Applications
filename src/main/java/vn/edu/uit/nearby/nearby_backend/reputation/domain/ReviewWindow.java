package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * FR-RP-02, BR-02: a party may review while {@code now ≤ completed_at +
 * review.window_days} (reading S2: day 14 is the last day, one second later is closed).
 */
public record ReviewWindow(Instant completedAt, Duration length) {

	public Instant closesAt() {
		return completedAt.plus(length);
	}

	public boolean isOpenAt(Instant now) {
		return !now.isAfter(closesAt());
	}

	/**
	 * Whole days left, counting a started day (A26 "số ngày còn lại"); 0 once closed.
	 */
	public long daysLeftAt(Instant now) {
		if (!isOpenAt(now)) {
			return 0;
		}
		Duration left = Duration.between(now, closesAt());
		boolean startedDay = !left.minusDays(left.toDays()).isZero();
		return left.toDays() + (startedDay ? 1 : 0);
	}

	/**
	 * @throws UnprocessableRequestException 422 {@code REVIEW_WINDOW_CLOSED} (UC-RV-01
	 * E1)
	 */
	public void requireOpenAt(Instant now) {
		if (!isOpenAt(now)) {
			throw new UnprocessableRequestException(ErrorCodes.REVIEW_WINDOW_CLOSED,
					"The review window of this transaction has closed.", Map.of("closesAt", closesAt().toString()));
		}
	}

}

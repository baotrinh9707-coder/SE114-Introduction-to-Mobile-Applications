package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * FR-MD-06: an appeal is accepted while {@code now ≤ starts_at + appeal.window_days}
 * (plan R9; the last second of day 14 is open, one second later is closed).
 */
public record AppealWindow(Instant opensAt, Duration length) {

	public Instant closesAt() {
		return opensAt.plus(length);
	}

	public boolean isOpenAt(Instant now) {
		return !now.isAfter(closesAt());
	}

	/**
	 * @throws ConflictException 409 {@code APPEAL_WINDOW_CLOSED} (FR-MD-06 "quá hạn:
	 * 409")
	 */
	public void requireOpenAt(Instant now) {
		if (!isOpenAt(now)) {
			throw new ConflictException(ErrorCodes.APPEAL_WINDOW_CLOSED,
					"The appeal window of this sanction has closed.", Map.of("closesAt", closesAt().toString()));
		}
	}

}

package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * When a dispute may be opened (FR-MD-07 "trong 7 ngày", plan D6): TRANSACTION and
 * PAYMENT while the transaction is ACCEPTED or until {@code dispute.window_days} after it
 * was COMPLETED or CANCELLED; REVIEW until {@code dispute.window_days} after the review
 * was published; NO_SHOW until the transaction's no-show contest deadline. The last
 * instant is inside the window.
 *
 * @param closesAt null while the window has no end yet
 */
public record DisputeWindow(@Nullable Instant closesAt) {

	/**
	 * TRANSACTION or PAYMENT on an ACCEPTED transaction.
	 */
	public static DisputeWindow whileTransactionOpen() {
		return new DisputeWindow(null);
	}

	/**
	 * @param anchor completion or cancellation of the transaction, or publication of the
	 * review
	 * @param length {@code dispute.window_days}
	 */
	public static DisputeWindow after(Instant anchor, Duration length) {
		return new DisputeWindow(anchor.plus(length));
	}

	/**
	 * NO_SHOW: the contest deadline set by the transaction (FR-TX-11).
	 */
	public static DisputeWindow until(Instant deadline) {
		return new DisputeWindow(deadline);
	}

	public boolean isOpenAt(Instant now) {
		return Optional.ofNullable(closesAt).map(end -> !now.isAfter(end)).orElse(true);
	}

	/**
	 * @throws ConflictException 409 {@code DISPUTE_WINDOW_CLOSED} (FR-MD-07 "ngoài cửa
	 * sổ: 409")
	 */
	public void requireOpenAt(Instant now) {
		if (!isOpenAt(now)) {
			throw new ConflictException(ErrorCodes.DISPUTE_WINDOW_CLOSED, "The dispute window has closed.",
					Map.of("closesAt", String.valueOf(closesAt)));
		}
	}

}

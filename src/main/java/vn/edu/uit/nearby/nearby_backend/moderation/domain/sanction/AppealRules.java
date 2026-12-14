package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * FR-MD-06, UC-SP-04: one appeal per sanction, by the sanctioned user, within
 * {@code appeal.window_days} of the sanction's start, while the sanction is ACTIVE (plan
 * R9, R23).
 */
public record AppealRules(Duration window) {

	/**
	 * @throws ConflictException 409 {@code APPEAL_EXISTS} for a second appeal
	 */
	public void requireNoEarlierAppeal(Optional<Appeal> earlierAppeal) {
		earlierAppeal.ifPresent(appeal -> {
			throw new ConflictException(ErrorCodes.APPEAL_EXISTS, "This sanction has already been appealed.",
					Map.of("appealId", appeal.getId().toString()));
		});
	}

	/**
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException 404
	 * {@code SANCTION_NOT_FOUND} when another user's sanction
	 * @throws ConflictException 409 {@code SANCTION_STATUS_CONFLICT} unless ACTIVE, 409
	 * {@code APPEAL_WINDOW_CLOSED} after the window
	 */
	public Appeal submit(Sanction sanction, AppealRequest request, Instant now) {
		sanction.requireOwnedBy(request.userId());
		if (!sanction.isActive()) {
			throw new ConflictException(ErrorCodes.SANCTION_STATUS_CONFLICT, "Only an active sanction can be appealed.",
					Map.of("status", sanction.getStatus().name()));
		}
		sanction.appealWindow(window).requireOpenAt(now);
		return Appeal.submitted(sanction.getId(), request, now);
	}

	/**
	 * @param statement FR-MD-06 "Nội dung kháng nghị", at most 1000 characters
	 */
	public record AppealRequest(UUID userId, String statement) {

	}

}

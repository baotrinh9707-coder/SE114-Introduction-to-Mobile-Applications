package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * Nobody contested a no-show report within {@code trade.noshow_contest_hours}; Reputation
 * applies the penalty (TX-W4).
 */
public record NoShowConfirmed(UUID appointmentId, UUID transactionId, UUID reporterId, UUID reportedUserId,
		Instant occurredAt) {

}

package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * A party reported the other absent (UC-TX-10); the reported party may contest until
 * {@code contestDeadlineAt}.
 */
public record NoShowReported(UUID appointmentId, UUID transactionId, UUID reporterId, UUID reportedUserId,
		Instant contestDeadlineAt, Instant occurredAt) {

}

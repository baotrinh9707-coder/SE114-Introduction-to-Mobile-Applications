package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.UUID;

/**
 * The user who opened a dispute withdrew it while it was still OPEN
 * ({@code tab:sm-moderation}).
 */
public record DisputeWithdrawn(UUID disputeId, String type, UUID transactionId, UUID raisedBy, UUID againstUserId,
		Instant occurredAt) {

}

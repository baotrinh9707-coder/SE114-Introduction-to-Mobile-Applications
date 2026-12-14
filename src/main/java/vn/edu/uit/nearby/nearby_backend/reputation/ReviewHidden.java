package vn.edu.uit.nearby.nearby_backend.reputation;

import java.time.Instant;
import java.util.UUID;

/**
 * A moderator hid a review, or a REVIEW dispute was upheld (FR-RP-11,
 * {@code tab:sm-review} → HIDDEN). Reputation recomputes the reviewee without it.
 */
public record ReviewHidden(UUID reviewId, UUID transactionId, UUID reviewerId, UUID revieweeId, UUID moderatorId,
		String reason, Instant occurredAt) {

}

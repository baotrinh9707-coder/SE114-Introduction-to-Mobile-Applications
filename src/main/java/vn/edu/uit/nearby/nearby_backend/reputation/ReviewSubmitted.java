package vn.edu.uit.nearby.nearby_backend.reputation;

import java.time.Instant;
import java.util.UUID;

/**
 * A party submitted a review, PENDING (FR-RP-02, UC-RV-01 step 9). Moderation R2 checks
 * banned words on it (register RP-W7).
 */
public record ReviewSubmitted(UUID reviewId, UUID transactionId, UUID reviewerId, UUID revieweeId, Instant occurredAt) {

}

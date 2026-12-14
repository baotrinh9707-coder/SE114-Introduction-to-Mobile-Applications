package vn.edu.uit.nearby.nearby_backend.reputation;

import java.time.Instant;
import java.util.UUID;

/**
 * A review became PUBLISHED, because the partner reviewed too or {@code publish_at}
 * passed (FR-RP-04, UC-SY-04). Reputation recomputes the reviewee (UC-SY-01); chat tells
 * the reviewee (REVIEW_PUBLISHED, register NT-W3).
 */
public record ReviewPublished(UUID reviewId, UUID transactionId, UUID reviewerId, UUID revieweeId,
		Instant publishedAt) {

}

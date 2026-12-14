package vn.edu.uit.nearby.nearby_backend.reputation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * A review as moderators see it (report snapshot, dispute evidence).
 *
 * @param status PENDING, PENDING_MODERATION, PUBLISHED or HIDDEN
 * @param tagCodes every chosen tag, positive and negative
 */
public record ModeratedReview(UUID id, UUID transactionId, UUID reviewerId, UUID revieweeId, int stars,
		@Nullable String comment, List<String> tagCodes, String status, Instant createdAt,
		@Nullable Instant publishedAt) {

}

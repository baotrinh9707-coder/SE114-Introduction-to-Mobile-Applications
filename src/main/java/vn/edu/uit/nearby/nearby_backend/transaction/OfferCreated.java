package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * An offer was made (UC-TX-01). Consumed by chat (conversation, system message) and
 * notification.
 */
public record OfferCreated(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, long price,
		Instant expiresAt, Instant occurredAt) {

}

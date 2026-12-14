package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * A transaction became ACCEPTED: an accepted offer, a reservation or a sale marked to a
 * chat partner. Consumed by payment (methods), chat and notification.
 */
public record TransactionAccepted(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, String origin,
		long price, Instant occurredAt) {

}

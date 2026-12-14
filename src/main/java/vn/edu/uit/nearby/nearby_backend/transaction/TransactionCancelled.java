package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * An ACCEPTED transaction is CANCELLED. {@code cancelledBy} is null when the system
 * cancelled it; {@code cause} then names why, such as {@code SANCTION}. Payment refunds
 * held money or voids a QR on it.
 */
public record TransactionCancelled(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, String reasonCode,
		@Nullable UUID cancelledBy, @Nullable String cause, boolean lateCancellation, Instant occurredAt) {

}

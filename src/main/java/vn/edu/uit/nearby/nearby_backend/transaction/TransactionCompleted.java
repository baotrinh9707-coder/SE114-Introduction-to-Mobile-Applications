package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * A transaction is COMPLETED, by both confirmations or by the 72-hour rule
 * ({@code autoConfirmed}). Consumed by listing, reputation (review window), payment
 * (release), chat and notification.
 */
public record TransactionCompleted(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, long price,
		boolean autoConfirmed, Instant occurredAt) {

}

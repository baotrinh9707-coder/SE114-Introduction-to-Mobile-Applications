package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * The seller marked the listing sold to the buyer (UC-LS-05); the buyer may deny until
 * {@code denyUntil}.
 */
public record SaleMarked(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, long price, Instant denyUntil,
		Instant occurredAt) {

}

package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * The buyer withdrew an offer (UC-TX-04).
 */
public record OfferWithdrawn(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, Instant occurredAt) {

}

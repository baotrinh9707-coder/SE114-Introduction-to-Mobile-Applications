package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * An offer was not answered within {@code offer.ttl_hours} (UC-SY-02).
 */
public record OfferExpired(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, Instant occurredAt) {

}

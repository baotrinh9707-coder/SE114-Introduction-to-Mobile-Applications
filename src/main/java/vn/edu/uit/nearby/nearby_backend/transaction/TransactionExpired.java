package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * An ACCEPTED transaction had no confirmation within {@code trade.accepted_ttl_days}
 * (UC-SY-02).
 */
public record TransactionExpired(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, Instant occurredAt) {

}

package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * The buyer denied a sale marked to them; the transaction is CANCELLED with BUYER_DENIED
 * and the listing is ACTIVE again.
 */
public record SaleDenied(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, Instant occurredAt) {

}

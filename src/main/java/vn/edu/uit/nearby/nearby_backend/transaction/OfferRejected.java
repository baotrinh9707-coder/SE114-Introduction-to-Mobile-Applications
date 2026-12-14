package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * An OFFERED transaction became REJECTED: by the seller ({@code cause} null) or by the
 * system with the cause, such as {@code LISTING_TAKEN} or {@code SANCTION}.
 */
public record OfferRejected(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId, @Nullable String cause,
		Instant occurredAt) {

}

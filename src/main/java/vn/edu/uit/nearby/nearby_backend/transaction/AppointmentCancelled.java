package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * A CONFIRMED meeting was cancelled by a party ({@code cancelledBy}) or because the
 * transaction ended ({@code cancelledBy} null).
 */
public record AppointmentCancelled(UUID appointmentId, UUID transactionId, UUID buyerId, UUID sellerId,
		@Nullable UUID cancelledBy, Instant meetAt, Instant occurredAt) {

}

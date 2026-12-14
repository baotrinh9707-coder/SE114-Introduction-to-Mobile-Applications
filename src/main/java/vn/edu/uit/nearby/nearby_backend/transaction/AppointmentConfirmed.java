package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * The other party confirmed a meeting.
 */
public record AppointmentConfirmed(UUID appointmentId, UUID transactionId, UUID confirmedBy, UUID counterpartId,
		Instant meetAt, String placeName, Instant occurredAt) {

}

package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * A party proposed a meeting (FR-TX-07), possibly replacing an earlier proposal.
 */
public record AppointmentProposed(UUID appointmentId, UUID transactionId, UUID proposedBy, UUID counterpartId,
		Instant meetAt, String placeName, Instant occurredAt) {

}

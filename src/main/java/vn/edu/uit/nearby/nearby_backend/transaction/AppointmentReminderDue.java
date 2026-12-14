package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * UC-SY-06: a CONFIRMED meeting starts within {@code appointment.reminder_minutes}; both
 * parties are reminded once.
 */
public record AppointmentReminderDue(UUID appointmentId, UUID transactionId, UUID buyerId, UUID sellerId,
		Instant meetAt, String placeName, Instant occurredAt) {

}

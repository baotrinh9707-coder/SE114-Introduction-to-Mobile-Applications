package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * A party cancelled within {@code trade.late_cancel_hours} of a CONFIRMED meeting
 * (BR-13); Reputation applies the penalty after the dispute window (TX-W4).
 */
public record LateCancellationRecorded(UUID transactionId, UUID userId, UUID counterpartId, Instant occurredAt) {

}

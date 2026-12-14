package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * The gateway returned price + fee to the buyer (FR-PM-08).
 */
public record RefundCompleted(UUID refundId, UUID paymentId, UUID transactionId, UUID buyerId, UUID sellerId,
		long amount, String reason, Instant occurredAt) {

}

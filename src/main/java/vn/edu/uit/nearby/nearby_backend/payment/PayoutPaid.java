package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * Finance marked the seller's payout paid (FR-PM-07).
 */
public record PayoutPaid(UUID payoutId, UUID paymentId, UUID transactionId, UUID sellerId, long amount,
		Instant occurredAt) {

}

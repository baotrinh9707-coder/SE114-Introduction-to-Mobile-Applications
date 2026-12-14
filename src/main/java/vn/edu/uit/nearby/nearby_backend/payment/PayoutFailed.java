package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * The bank refused a payout; it goes back to PENDING when the seller saves a payout
 * account (tab:sm-payout).
 */
public record PayoutFailed(UUID payoutId, UUID paymentId, UUID transactionId, UUID sellerId, long amount, String reason,
		Instant occurredAt) {

}

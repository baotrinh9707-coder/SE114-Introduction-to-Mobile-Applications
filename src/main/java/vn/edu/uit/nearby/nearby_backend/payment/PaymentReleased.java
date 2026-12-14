package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * Held money was released when the transaction completed (FR-PM-07, UC-SY-13): the price
 * is owed to the seller through a payout, the fee is the platform's.
 */
public record PaymentReleased(UUID paymentId, UUID transactionId, UUID buyerId, UUID sellerId, long amount, long fee,
		Instant occurredAt) {

}

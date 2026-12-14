package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * A payout waits because the seller has no payout account (FR-PM-07 "nhắc người bán").
 * Name chosen (plan DEC-PM-10); chat reminds the seller.
 */
public record PayoutAccountRequired(UUID payoutId, UUID transactionId, UUID sellerId, long amount, Instant occurredAt) {

}

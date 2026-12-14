package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * A refund ran out of attempts and waits for Finance (FR-PM-08, W08).
 */
public record RefundFailed(UUID refundId, UUID paymentId, UUID transactionId, UUID buyerId, long amount,
		@Nullable String lastError, Instant occurredAt) {

}

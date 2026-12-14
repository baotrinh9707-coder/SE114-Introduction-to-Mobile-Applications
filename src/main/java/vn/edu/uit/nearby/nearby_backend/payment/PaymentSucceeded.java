package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * A Safe Payment is SUCCEEDED_HELD: the gateway holds price + fee for the seller until
 * the transaction completes (FR-PM-04, UC-PM-05 step 8). Chat tells both parties and asks
 * the seller to deliver.
 */
public record PaymentSucceeded(UUID paymentId, UUID transactionId, UUID buyerId, UUID sellerId, long amount, long fee,
		String provider, Instant occurredAt) {

}

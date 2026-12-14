package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * The gateway refused a Safe Payment (UC-PM-05 E4); the buyer may start a new one or
 * change the method.
 */
public record PaymentFailed(UUID paymentId, UUID transactionId, UUID buyerId, UUID sellerId,
		@Nullable String failureCode, Instant occurredAt) {

}

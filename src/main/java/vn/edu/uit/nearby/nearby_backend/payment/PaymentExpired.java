package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * A Safe Payment link ran out without success, or its transaction ended while it was
 * PENDING (UC-PM-05 E5, E6).
 */
public record PaymentExpired(UUID paymentId, UUID transactionId, UUID buyerId, UUID sellerId, Instant occurredAt) {

}

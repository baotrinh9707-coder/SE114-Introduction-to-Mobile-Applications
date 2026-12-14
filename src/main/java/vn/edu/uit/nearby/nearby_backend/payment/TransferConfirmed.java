package vn.edu.uit.nearby.nearby_backend.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * The seller confirmed that the VietQR transfer arrived (UC-PM-04): CONFIRMED_BY_SELLER.
 * Name chosen (plan DEC-PM-10); chat posts the system message.
 */
public record TransferConfirmed(UUID paymentId, UUID transactionId, UUID buyerId, UUID sellerId, long amount,
		Instant occurredAt) {

}

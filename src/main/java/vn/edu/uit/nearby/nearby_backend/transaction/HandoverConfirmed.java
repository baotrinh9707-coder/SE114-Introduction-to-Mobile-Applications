package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * The seller confirmed the handover (UC-TX-07). {@code completesTransaction} is true when
 * this second confirmation completed the transaction; {@code TransactionCompleted}
 * follows in the same commit.
 */
public record HandoverConfirmed(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId,
		boolean completesTransaction, Instant occurredAt) {

}

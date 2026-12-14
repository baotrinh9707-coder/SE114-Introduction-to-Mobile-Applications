package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * The buyer confirmed receipt (UC-TX-08). {@code completesTransaction} is true when this
 * second confirmation completed the transaction; {@code TransactionCompleted} follows in
 * the same commit.
 */
public record ReceiptConfirmed(UUID transactionId, UUID listingId, UUID buyerId, UUID sellerId,
		boolean completesTransaction, Instant occurredAt) {

}

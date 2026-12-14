package vn.edu.uit.nearby.nearby_backend.transaction;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * What other modules may know about a transaction: Payment (prices, parties, state,
 * hold), Chat and Reputation.
 *
 * @param status a {@code transactions.status} value, such as {@code ACCEPTED}
 * @param paymentMethod CASH, BANK_TRANSFER_QR or SAFE_PAYMENT
 * @param paymentStatus the copy Payment keeps here, {@code NONE} without a payment
 * @param onHold an open dispute holds it: no release and no payout (FR-PM-09)
 * @param completedAt when it became COMPLETED; null before (the review window, FR-RP-02)
 * @param autoConfirmed completed by the 72-hour rule (c × 0.8, FR-RP-06)
 * @param cancelledAt when it became CANCELLED; null otherwise (the dispute window,
 * FR-MD-07)
 */
public record TransactionSnapshot(UUID id, UUID listingId, UUID buyerId, UUID sellerId, String status, long listPrice,
		long price, String paymentMethod, String paymentStatus, boolean onHold, long version,
		@Nullable Instant completedAt, boolean autoConfirmed, @Nullable Instant cancelledAt) {

	public static final String ACCEPTED = "ACCEPTED";

	public static final String COMPLETED = "COMPLETED";

	public static final String CANCELLED = "CANCELLED";

	/**
	 * A snapshot without the completion facts, for callers written before Reputation
	 * (plan D4).
	 */
	public TransactionSnapshot(UUID id, UUID listingId, UUID buyerId, UUID sellerId, String status, long listPrice,
			long price, String paymentMethod, String paymentStatus, boolean onHold, long version) {
		this(id, listingId, buyerId, sellerId, status, listPrice, price, paymentMethod, paymentStatus, onHold, version,
				null, false, null);
	}

	public boolean isParty(UUID userId) {
		return buyerId.equals(userId) || sellerId.equals(userId);
	}

	public boolean isCompleted() {
		return COMPLETED.equals(status);
	}

}

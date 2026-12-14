package vn.edu.uit.nearby.nearby_backend.payment;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * For Moderation (register PM-W1): a dispute upheld for the buyer returns the held money
 * in full (FR-PM-08, FR-MD-07). Joins the caller's database transaction; the provider is
 * called afterwards by the refund job.
 */
public interface RefundRequests {

	/**
	 * Voids an issued QR, closes a PENDING Safe Payment and starts the refund of a held
	 * one. Asking again changes nothing.
	 * @param requestedBy the moderator or Finance user, null when automatic
	 * @return what happened to the transaction's payment
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException
	 * {@code PAYMENT_ALREADY_RELEASED} when the money was already released
	 */
	RefundOutcome request(UUID transactionId, RefundReason reason, @Nullable UUID requestedBy);

	enum RefundOutcome {

		/** No payment holds money: CASH, a confirmed VietQR or nothing at all. */
		NOTHING_TO_REFUND,

		/** A QR was voided or a PENDING Safe Payment closed; no money had moved. */
		CLOSED_WITHOUT_MONEY,

		/** REFUND_PENDING: the refund job returns price + fee. */
		REFUND_STARTED,

		/** A refund already exists for this payment. */
		ALREADY_REFUNDING

	}

}

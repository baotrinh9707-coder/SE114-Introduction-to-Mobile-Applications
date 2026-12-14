package vn.edu.uit.nearby.nearby_backend.transaction;

import java.util.UUID;

/**
 * For Payment (decision D1): keeps the copy of the current payment state on the
 * transaction ({@code transactions.payment_status}), so Transaction never depends on
 * Payment. Joins the caller's database transaction.
 */
public interface TransactionPaymentStatus {

	/**
	 * @param paymentStatus {@code NONE} or a state of {@code tab:sm-payment}, such as
	 * {@code SUCCEEDED_HELD}
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException
	 * {@code TRANSACTION_NOT_FOUND}
	 */
	void record(UUID transactionId, String paymentStatus);

	/**
	 * FR-PM-01: stores the buyer's choice in {@code transactions.payment_method} after
	 * Payment checked the method's own rules, with a SET_PAYMENT_METHOD history row.
	 * @param paymentMethod CASH, BANK_TRANSFER_QR or SAFE_PAYMENT
	 * @return the transaction's version after the change
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException
	 * {@code TRANSACTION_NOT_FOUND}, also for someone who is not a party
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * {@code ACCESS_DENIED} for the seller
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException
	 * {@code TRANSACTION_NOT_ACCEPTED} or {@code VERSION_CONFLICT}
	 */
	long recordMethod(UUID transactionId, UUID buyerId, String paymentMethod, long expectedVersion);

}

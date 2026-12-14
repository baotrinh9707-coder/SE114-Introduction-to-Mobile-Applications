package vn.edu.uit.nearby.nearby_backend.transaction;

/**
 * How a resolved dispute ends the hold of an ACCEPTED transaction (UC-AD-06 step 7, A1,
 * A2; moderation plan R13; register MD-W2).
 */
public enum DisputeSettlement {

	/**
	 * No money action: the timers run again, every deadline moved by the time on hold.
	 */
	RESUME,

	/**
	 * REFUND: CANCELLED without a penalty, cause {@code DISPUTE}; Payment refunds the
	 * held money from {@code TransactionCancelled}.
	 */
	CANCEL,

	/**
	 * RELEASE: COMPLETED, so Payment releases the held money from
	 * {@code TransactionCompleted}.
	 */
	COMPLETE

}

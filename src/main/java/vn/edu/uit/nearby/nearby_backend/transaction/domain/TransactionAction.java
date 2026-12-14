package vn.edu.uit.nearby.nearby_backend.transaction.domain;

/**
 * The actions written to {@code transaction_status_history.action} (data dictionary,
 * FR-TX-13).
 */
public enum TransactionAction {

	OFFER, ACCEPT, REJECT, WITHDRAW, EXPIRE, RESERVE, MARK_SOLD, DENY_SALE, CONFIRM_HANDOVER, CONFIRM_RECEIPT,
	AUTO_COMPLETE, CANCEL, SET_PAYMENT_METHOD, HOLD, RESUME

}

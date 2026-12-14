package vn.edu.uit.nearby.nearby_backend.transaction.domain;

/**
 * How a transaction began (data dictionary {@code transactions.origin}): a buyer's offer
 * (UC-TX-01), a seller's reservation for a chat partner (UC-TX-05) or a sale marked to a
 * chat partner (UC-LS-05).
 */
public enum TransactionOrigin {

	OFFER, RESERVATION, MARK_SOLD

}

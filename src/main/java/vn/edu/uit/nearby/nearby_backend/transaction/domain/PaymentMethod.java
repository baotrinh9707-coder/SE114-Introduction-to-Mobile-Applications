package vn.edu.uit.nearby.nearby_backend.transaction.domain;

/**
 * {@code transactions.payment_method} (FR-PM-01). CASH is the default and the only method
 * of a free item (BR-09).
 */
public enum PaymentMethod {

	CASH, BANK_TRANSFER_QR, SAFE_PAYMENT

}

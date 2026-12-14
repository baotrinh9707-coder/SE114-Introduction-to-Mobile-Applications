package vn.edu.uit.nearby.nearby_backend.payment.domain;

/**
 * The three ways to pay an ACCEPTED transaction (FR-PM-01). CASH is the default and
 * creates no payment row; the other two do ({@code payments.method}).
 */
public enum PaymentMethod {

	CASH, BANK_TRANSFER_QR, SAFE_PAYMENT;

	public boolean createsPaymentRow() {
		return this != CASH;
	}

}

package vn.edu.uit.nearby.nearby_backend.payment;

/**
 * Why held money goes back to the buyer ({@code refunds.reason}, FR-PM-08).
 */
public enum RefundReason {

	TRANSACTION_CANCELLED, TRANSACTION_EXPIRED, DISPUTE_UPHELD, SANCTION

}

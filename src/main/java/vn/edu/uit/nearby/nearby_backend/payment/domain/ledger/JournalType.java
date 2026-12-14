package vn.edu.uit.nearby.nearby_backend.payment.domain.ledger;

/**
 * One business movement of money ({@code ledger_entries.journal_type}).
 */
public enum JournalType {

	CAPTURE, RELEASE, PAYOUT, REFUND_REQUEST, REFUND_SETTLE, REVERSAL

}

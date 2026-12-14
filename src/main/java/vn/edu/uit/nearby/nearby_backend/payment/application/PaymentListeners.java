package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AccountDeleted;
import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionExpired;

/**
 * What Payment does when a transaction ends (appB events table): COMPLETED releases held
 * money (UC-SY-13); CANCELLED and EXPIRED void a QR, close a PENDING Safe Payment and
 * refund held money (FR-PM-08; a sanction arrives as a cancellation with cause SANCTION,
 * plan R5; a dispute decided for the buyer with cause DISPUTE, FR-MD-07). A deleted
 * account's payout accounts are shredded (R6). Each listener changes nothing when the
 * event arrives again.
 */
@Component
class PaymentListeners {

	static final String SANCTION = "SANCTION";

	static final String DISPUTE = "DISPUTE";

	private final ReleaseService releases;

	private final RefundService refunds;

	private final PayoutAccountService accounts;

	PaymentListeners(ReleaseService releases, RefundService refunds, PayoutAccountService accounts) {
		this.releases = releases;
		this.refunds = refunds;
		this.accounts = accounts;
	}

	@ApplicationModuleListener
	void onTransactionCompleted(TransactionCompleted event) {
		releases.releaseForTransaction(event.transactionId());
	}

	@ApplicationModuleListener
	void onTransactionCancelled(TransactionCancelled event) {
		close(event.transactionId(), refundReasonOf(event.cause()));
	}

	@ApplicationModuleListener
	void onTransactionExpired(TransactionExpired event) {
		close(event.transactionId(), RefundReason.TRANSACTION_EXPIRED);
	}

	@ApplicationModuleListener
	void onAccountDeleted(AccountDeleted event) {
		accounts.forget(event.userId());
	}

	private static RefundReason refundReasonOf(@Nullable String cause) {
		if (SANCTION.equals(cause)) {
			return RefundReason.SANCTION;
		}
		return DISPUTE.equals(cause) ? RefundReason.DISPUTE_UPHELD : RefundReason.TRANSACTION_CANCELLED;
	}

	private void close(UUID transactionId, RefundReason reason) {
		refunds.closeForTransaction(transactionId, reason, null);
	}

}

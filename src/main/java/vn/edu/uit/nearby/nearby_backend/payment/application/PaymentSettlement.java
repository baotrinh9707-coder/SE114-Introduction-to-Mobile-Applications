package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * Applies what the provider said about a payment, from a callback (UC-PM-07) or a status
 * query (FR-PM-05), on a payment the caller has locked. Applying the same success twice
 * changes nothing (FR-PM-05 acceptance), a wrong amount is never a success, and a success
 * that arrives after EXPIRED or FAILED is captured and refunded at once (PD-11).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class PaymentSettlement {

	private static final Logger log = LoggerFactory.getLogger(PaymentSettlement.class);

	private final PaymentBook book;

	private final RefundService refunds;

	private final TransactionLookup transactions;

	PaymentSettlement(PaymentBook book, RefundService refunds, TransactionLookup transactions) {
		this.book = book;
		this.refunds = refunds;
		this.transactions = transactions;
	}

	CallbackOutcome succeeded(Payment payment, String gatewayTxnId, long paidVnd) {
		if (gatewayTxnId.equals(payment.getGatewayTxnId())) {
			return CallbackOutcome.DUPLICATE;
		}
		if (payment.getMethod() != PaymentMethod.SAFE_PAYMENT) {
			return CallbackOutcome.IGNORED;
		}
		if (paidVnd != payment.totalAmount()) {
			log.warn("Payment {} reported paid {} VND but the order is {} VND; not marked paid, Finance must check",
					payment.getId(), paidVnd, payment.totalAmount());
			return CallbackOutcome.AMOUNT_MISMATCH;
		}
		Instant now = book.now();
		if (payment.getStatus() == PaymentStatus.PENDING) {
			payment.succeed(gatewayTxnId, now);
			book.captured(payment);
			refundIfTheTransactionEnded(payment);
			return CallbackOutcome.APPLIED;
		}
		if (payment.isLateSuccessCandidate()) {
			payment.recordLateCapture(gatewayTxnId, now);
			book.capturedLate(payment);
			refunds.start(payment, lateRefundReason(payment), null);
			log.warn("Late success for payment {} ({}): refunded automatically", payment.getId(), payment.getStatus());
			return CallbackOutcome.IGNORED;
		}
		return CallbackOutcome.IGNORED;
	}

	CallbackOutcome failed(Payment payment, String failureCode) {
		if (payment.getStatus() == PaymentStatus.FAILED) {
			return CallbackOutcome.DUPLICATE;
		}
		if (payment.getStatus() != PaymentStatus.PENDING) {
			return CallbackOutcome.IGNORED;
		}
		payment.fail(failureCode, book.now());
		book.failed(payment);
		return CallbackOutcome.APPLIED;
	}

	void expired(Payment payment) {
		payment.expire(null, book.now());
		book.expired(payment);
	}

	/**
	 * The transaction was cancelled or expired while the buyer was paying (UC-PM-05 E6):
	 * the money goes straight back.
	 */
	private void refundIfTheTransactionEnded(Payment payment) {
		String status = transactions.find(payment.getTransactionId())
			.map(TransactionSnapshot::status)
			.orElse(TransactionSnapshot.ACCEPTED);
		if (!TransactionSnapshot.ACCEPTED.equals(status) && !TransactionSnapshot.COMPLETED.equals(status)) {
			refunds.start(payment,
					"EXPIRED".equals(status) ? RefundReason.TRANSACTION_EXPIRED : RefundReason.TRANSACTION_CANCELLED,
					null);
		}
	}

	private static RefundReason lateRefundReason(Payment payment) {
		return Payment.CANCELLED_WITH_TRANSACTION.equals(payment.getFailureCode()) ? RefundReason.TRANSACTION_CANCELLED
				: RefundReason.TRANSACTION_EXPIRED;
	}

}

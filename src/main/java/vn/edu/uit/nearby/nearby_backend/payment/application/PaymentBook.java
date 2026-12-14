package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.payment.PaymentExpired;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentFailed;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentReleased;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentSucceeded;
import vn.edu.uit.nearby.nearby_backend.payment.PayoutPaid;
import vn.edu.uit.nearby.nearby_backend.payment.RefundCompleted;
import vn.edu.uit.nearby.nearby_backend.payment.RefundFailed;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payout;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Refund;
import vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.Journals;
import vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerJournal;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.LedgerRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionPaymentStatus;

/**
 * Writes what follows a money state change, in the same database transaction: the journal
 * of SRS appendix D (FR-PM-06), the copy of the payment state on the transaction (plan
 * PD-1) and the event for Chat and notifications. One method per business event.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class PaymentBook {

	private final PaymentRepository payments;

	private final LedgerRepository ledger;

	private final TransactionPaymentStatus transactionPaymentStatus;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	PaymentBook(PaymentRepository payments, LedgerRepository ledger, TransactionPaymentStatus transactionPaymentStatus,
			ApplicationEventPublisher events, Clock clock) {
		this.payments = payments;
		this.ledger = ledger;
		this.transactionPaymentStatus = transactionPaymentStatus;
		this.events = events;
		this.clock = clock;
	}

	Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MILLIS);
	}

	/**
	 * A QR issued, voided or confirmed: no money moved, so no journal (BR-10).
	 */
	void changed(Payment payment) {
		payments.saveAndFlush(payment);
		copyStatus(payment);
	}

	void captured(Payment payment) {
		payments.saveAndFlush(payment);
		write(Journals.capture(subject(payment)), "Safe Payment captured");
		copyStatus(payment);
		events.publishEvent(new PaymentSucceeded(payment.getId(), payment.getTransactionId(), payment.getPayerId(),
				payment.getPayeeId(), payment.getAmount(), payment.getFee(), payment.getProvider(), now()));
	}

	/**
	 * A success after EXPIRED or FAILED: the money was taken, so it is in the ledger, and
	 * the refund that follows returns it (plan PD-11).
	 */
	void capturedLate(Payment payment) {
		payments.saveAndFlush(payment);
		write(Journals.capture(subject(payment)), "Late success, refunded automatically");
	}

	void failed(Payment payment) {
		payments.saveAndFlush(payment);
		copyStatus(payment);
		events.publishEvent(new PaymentFailed(payment.getId(), payment.getTransactionId(), payment.getPayerId(),
				payment.getPayeeId(), payment.getFailureCode(), now()));
	}

	void expired(Payment payment) {
		payments.saveAndFlush(payment);
		copyStatus(payment);
		events.publishEvent(new PaymentExpired(payment.getId(), payment.getTransactionId(), payment.getPayerId(),
				payment.getPayeeId(), now()));
	}

	void released(Payment payment) {
		payments.saveAndFlush(payment);
		write(Journals.release(subject(payment)), "Released on completion");
		copyStatus(payment);
		events.publishEvent(new PaymentReleased(payment.getId(), payment.getTransactionId(), payment.getPayerId(),
				payment.getPayeeId(), payment.getAmount(), payment.getFee(), now()));
	}

	void refundRequested(Payment payment, Refund refund) {
		payments.saveAndFlush(payment);
		write(Journals.refundRequest(subject(payment), refund.getId()), "Refund " + refund.getReason());
		copyStatus(payment);
	}

	void refundSettled(Payment payment, Refund refund) {
		payments.saveAndFlush(payment);
		write(Journals.refundSettle(subject(payment), refund.getId()), "Refund settled");
		copyStatus(payment);
		events.publishEvent(new RefundCompleted(refund.getId(), payment.getId(), payment.getTransactionId(),
				payment.getPayerId(), payment.getPayeeId(), refund.getAmount(), refund.getReason().name(), now()));
	}

	void refundGaveUp(Payment payment, Refund refund) {
		payments.saveAndFlush(payment);
		copyStatus(payment);
		events.publishEvent(new RefundFailed(refund.getId(), payment.getId(), payment.getTransactionId(),
				payment.getPayerId(), refund.getAmount(), refund.getLastError(), now()));
	}

	void payoutPaid(Payment payment, Payout payout) {
		write(Journals.payout(subject(payment), payout.getId()), "Payout batch " + payout.getBatchRef());
		events.publishEvent(new PayoutPaid(payout.getId(), payment.getId(), payment.getTransactionId(),
				payout.getSellerId(), payout.getAmount(), now()));
	}

	private void write(LedgerJournal journal, String memo) {
		ledger.append(journal, memo, now());
	}

	private void copyStatus(Payment payment) {
		transactionPaymentStatus.record(payment.getTransactionId(), payment.getStatus().name());
	}

	static Journals.Subject subject(Payment payment) {
		return new Journals.Subject(payment.getId(), payment.getTransactionId(), payment.getPayerId(),
				payment.getPayeeId(), payment.getAmount(), payment.getFee());
	}

}

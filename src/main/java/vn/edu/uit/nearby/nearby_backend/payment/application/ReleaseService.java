package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.payment.PayoutAccountRequired;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment.ReleaseCondition;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payout;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutAccountRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-SY-13 (FR-PM-07, FR-PM-09, BR-11): held money is released when the transaction is
 * COMPLETED and no dispute holds it, with the RELEASE journal and exactly one payout. The
 * payout waits for the seller's payout account and its 24-hour lock (FR-PM-02); without
 * an account the seller is reminded ({@code PayoutAccountRequired}). A release that had
 * to wait is retried by the job.
 */
@Service
public class ReleaseService {

	private static final Logger log = LoggerFactory.getLogger(ReleaseService.class);

	private final PaymentRepository payments;

	private final PayoutRepository payouts;

	private final PayoutAccountRepository accounts;

	private final TransactionLookup transactions;

	private final PaymentBook book;

	private final ApplicationEventPublisher events;

	private final TransactionTemplate eachInItsOwnTransaction;

	ReleaseService(PaymentRepository payments, PayoutRepository payouts, PayoutAccountRepository accounts,
			TransactionLookup transactions, PaymentBook book, ApplicationEventPublisher events,
			PlatformTransactionManager transactionManager) {
		this.payments = payments;
		this.payouts = payouts;
		this.accounts = accounts;
		this.transactions = transactions;
		this.book = book;
		this.events = events;
		this.eachInItsOwnTransaction = new TransactionTemplate(transactionManager);
		this.eachInItsOwnTransaction.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
	}

	/**
	 * @return true when the money was released now
	 */
	@Transactional
	public boolean releaseForTransaction(UUID transactionId) {
		Optional<Payment> held = payments
			.findIdByTransactionInStatus(transactionId, List.of(PaymentStatus.SUCCEEDED_HELD))
			.flatMap(payments::findLockedById)
			.filter(payment -> payment.getStatus() == PaymentStatus.SUCCEEDED_HELD);
		if (held.isEmpty()) {
			return false;
		}
		Payment payment = held.get();
		TransactionSnapshot transaction = transactions.find(transactionId).orElseThrow();
		Instant now = book.now();
		if (!payment.release(
				new ReleaseCondition(TransactionSnapshot.COMPLETED.equals(transaction.status()), transaction.onHold()),
				now)) {
			return false;
		}
		book.released(payment);
		Optional<PayoutAccount> account = accounts.findActiveByUserId(payment.getPayeeId());
		Instant earliest = account.map(PayoutAccount::getPayoutLockedUntil).filter(now::isBefore).orElse(now);
		Payout payout = payouts
			.saveAndFlush(Payout.forRelease(payment.getId(), payment.getPayeeId(), payment.getAmount(), earliest, now));
		if (account.isEmpty()) {
			events.publishEvent(new PayoutAccountRequired(payout.getId(), transactionId, payment.getPayeeId(),
					payout.getAmount(), now));
		}
		return true;
	}

	/**
	 * The job's sweep: held payments whose transaction has completed meanwhile, for
	 * example after a dispute ended (FR-PM-09 "hoãn tới khi giải quyết").
	 * @return the payments released
	 */
	public int releaseDue() {
		int released = 0;
		for (UUID paymentId : payments.findIdsByStatus(PaymentStatus.SUCCEEDED_HELD)) {
			UUID transactionId = payments.findById(paymentId).map(Payment::getTransactionId).orElseThrow();
			try {
				Boolean done = eachInItsOwnTransaction.execute(status -> releaseForTransaction(transactionId));
				released += Boolean.TRUE.equals(done) ? 1 : 0;
			}
			catch (RuntimeException ex) {
				log.error("Release of payment {} failed", paymentId, ex);
			}
		}
		return released;
	}

}

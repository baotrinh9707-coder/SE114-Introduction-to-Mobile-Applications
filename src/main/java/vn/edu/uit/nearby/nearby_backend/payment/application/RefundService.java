package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.RefundRequests.RefundOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.RefundCall;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGatewayRegistry;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Refund;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.RefundRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

/**
 * FR-PM-08: the held money goes back in full when the transaction is cancelled or
 * expires, when a sanction cancels it, or when Moderation upholds a dispute (PM-W1). The
 * refund row and its REFUND_REQUEST journal are written with the state change; the
 * provider is called by {@link #attemptDue} with the back-off of PD-8.
 */
@Service
public class RefundService {

	private static final Logger log = LoggerFactory.getLogger(RefundService.class);

	private static final String SYSTEM = "system";

	private final PaymentRepository payments;

	private final RefundRepository refunds;

	private final PaymentGatewayRegistry gateways;

	private final PaymentBook book;

	private final TransactionTemplate eachInItsOwnTransaction;

	RefundService(PaymentRepository payments, RefundRepository refunds, PaymentGatewayRegistry gateways,
			PaymentBook book, PlatformTransactionManager transactionManager) {
		this.payments = payments;
		this.refunds = refunds;
		this.gateways = gateways;
		this.book = book;
		this.eachInItsOwnTransaction = new TransactionTemplate(transactionManager);
		this.eachInItsOwnTransaction.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
	}

	/**
	 * The transaction ended or a dispute was upheld: a QR is voided, a PENDING Safe
	 * Payment closed (UC-PM-05 E6) and held money refunded. Money already released is
	 * left alone ({@link #wasReleased}).
	 */
	@Transactional
	public RefundOutcome closeForTransaction(UUID transactionId, RefundReason reason, @Nullable UUID requestedBy) {
		Optional<Payment> live = payments.findIdByTransactionInStatus(transactionId, PaymentStatus.liveStatuses())
			.flatMap(payments::findLockedById);
		if (live.isEmpty()) {
			return outcomeWithoutLivePayment(transactionId);
		}
		Payment payment = live.get();
		Instant now = book.now();
		return switch (payment.getStatus()) {
			case QR_ISSUED -> {
				payment.voidQr(now);
				book.changed(payment);
				yield RefundOutcome.CLOSED_WITHOUT_MONEY;
			}
			case PENDING -> {
				payment.expire(Payment.CANCELLED_WITH_TRANSACTION, now);
				book.expired(payment);
				yield RefundOutcome.CLOSED_WITHOUT_MONEY;
			}
			default -> start(payment, reason, requestedBy);
		};
	}

	/**
	 * Starts the refund of a held payment, or of a late capture (PD-11). Joins the
	 * caller's database transaction; the payment must be locked.
	 */
	@Transactional
	public RefundOutcome start(Payment payment, RefundReason reason, @Nullable UUID requestedBy) {
		if (refunds.findByPaymentId(payment.getId()).isPresent()) {
			return RefundOutcome.ALREADY_REFUNDING;
		}
		Instant now = book.now();
		if (payment.getStatus() == PaymentStatus.SUCCEEDED_HELD) {
			payment.startRefund(now);
		}
		Refund refund = refunds.saveAndFlush(Refund.of(payment, reason, requestedBy, now));
		book.refundRequested(payment, refund);
		return RefundOutcome.REFUND_STARTED;
	}

	/**
	 * The refund job (every minute): each due refund in its own database transaction, so
	 * one provider failure stops nothing else.
	 * @return the refunds tried
	 */
	public int attemptDue(Instant now) {
		List<UUID> due = refunds.findDueIds(now);
		for (UUID refundId : due) {
			try {
				eachInItsOwnTransaction.executeWithoutResult(status -> attempt(refundId, now));
			}
			catch (RuntimeException ex) {
				log.error("Refund {} attempt failed unexpectedly", refundId, ex);
			}
		}
		return due.size();
	}

	/**
	 * W08: Finance starts a REFUND_FAILED refund again.
	 */
	@Transactional
	public Refund retryByFinance(UUID refundId) {
		Refund refund = refunds.findLockedById(refundId)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.REFUND_NOT_FOUND, "Refund not found."));
		Payment payment = payments.findLockedById(refund.getPaymentId()).orElseThrow();
		Instant now = book.now();
		refund.retryByFinance(now);
		payment.retryRefund(now);
		book.changed(payment);
		return refunds.saveAndFlush(refund);
	}

	private void attempt(UUID refundId, Instant now) {
		Refund refund = refunds.findLockedById(refundId).orElseThrow();
		if (!refund.isDue(now)) {
			return;
		}
		Payment payment = payments.findLockedById(refund.getPaymentId()).orElseThrow();
		refund.record(callProvider(payment, refund), now);
		refunds.saveAndFlush(refund);
		if (refund.getStatus() == PaymentStatus.REFUNDED) {
			payment.refundSettled(now);
			book.refundSettled(payment, refund);
		}
		else if (refund.getStatus() == PaymentStatus.REFUND_FAILED) {
			payment.refundGaveUp(now);
			book.refundGaveUp(payment, refund);
			log.warn("Refund {} of payment {} failed after every attempt: {}", refund.getId(), payment.getId(),
					refund.getLastError());
		}
	}

	private RefundAttempt callProvider(Payment payment, Refund refund) {
		String gatewayTxnId = payment.getGatewayTxnId();
		if (payment.getProvider() == null || gatewayTxnId == null) {
			return RefundAttempt.failed("NOT_CAPTURED");
		}
		UUID requestedBy = refund.getRequestedBy();
		RefundCall call = new RefundCall(payment.getGatewayOrderId(), gatewayTxnId, refund.getAmount(),
				payment.getCreatedAt(), refund.getId().toString().replace("-", ""),
				requestedBy == null ? SYSTEM : requestedBy.toString());
		try {
			return gateways.forPayment(payment.getProvider()).refund(call);
		}
		catch (ServiceUnavailableException | ConflictException ex) {
			return RefundAttempt.failed(ex.getCode());
		}
	}

	/**
	 * FR-MD-07: the transaction's latest payment was released to the seller.
	 */
	@Transactional(readOnly = true)
	public boolean wasReleased(UUID transactionId) {
		return payments.findFirstByTransactionIdOrderByCreatedAtDesc(transactionId)
			.map(payment -> payment.getStatus() == PaymentStatus.RELEASED)
			.orElse(false);
	}

	private RefundOutcome outcomeWithoutLivePayment(UUID transactionId) {
		Optional<Payment> latest = payments.findFirstByTransactionIdOrderByCreatedAtDesc(transactionId);
		if (latest.isEmpty()) {
			return RefundOutcome.NOTHING_TO_REFUND;
		}
		return switch (latest.get().getStatus()) {
			case REFUND_PENDING, REFUNDED, REFUND_FAILED -> RefundOutcome.ALREADY_REFUNDING;
			default -> RefundOutcome.NOTHING_TO_REFUND;
		};
	}

}

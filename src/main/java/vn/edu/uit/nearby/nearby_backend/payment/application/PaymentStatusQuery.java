package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderQuery;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderStatus;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGatewayRegistry;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;

/**
 * FR-PM-05 "truy vấn trạng thái nếu 5 phút không có IPN" (UC-PM-05 A2, plan FP6): a
 * PENDING Safe Payment older than 5 minutes is queried at most once a minute until 5
 * minutes after its link ended; PAID is applied like a callback, FAILED likewise, and a
 * payment still unpaid after that is EXPIRED ({@code PaymentExpired}).
 */
@Component
class PaymentStatusQuery {

	static final Duration QUIET_PERIOD = Duration.ofMinutes(5);

	static final Duration QUERY_INTERVAL = Duration.ofMinutes(1);

	static final Duration AFTER_LINK_END = Duration.ofMinutes(5);

	private static final Logger log = LoggerFactory.getLogger(PaymentStatusQuery.class);

	private final PaymentRepository payments;

	private final PaymentGatewayRegistry gateways;

	private final PaymentSettlement settlement;

	private final PaymentBook book;

	private final TransactionTemplate eachInItsOwnTransaction;

	PaymentStatusQuery(PaymentRepository payments, PaymentGatewayRegistry gateways, PaymentSettlement settlement,
			PaymentBook book, PlatformTransactionManager transactionManager) {
		this.payments = payments;
		this.gateways = gateways;
		this.settlement = settlement;
		this.book = book;
		this.eachInItsOwnTransaction = new TransactionTemplate(transactionManager);
		this.eachInItsOwnTransaction.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
	}

	/**
	 * @return the payments looked at
	 */
	int runAt(Instant now) {
		List<UUID> due = payments.findPendingIdsDueForQuery(now.minus(QUIET_PERIOD), now.minus(QUERY_INTERVAL));
		for (UUID paymentId : due) {
			try {
				eachInItsOwnTransaction.executeWithoutResult(status -> payments.findLockedById(paymentId)
					.filter(payment -> payment.getStatus() == PaymentStatus.PENDING)
					.ifPresent(payment -> queryOrExpire(payment, now)));
			}
			catch (RuntimeException ex) {
				log.error("Status query of payment {} failed", paymentId, ex);
			}
		}
		return due.size();
	}

	/**
	 * Asks the provider about a locked PENDING payment and applies the answer.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	CallbackOutcome queryLocked(Payment payment) {
		Instant now = book.now();
		payment.recordStatusQuery(now);
		OrderStatus status;
		try {
			status = gateways.forPayment(payment.getProvider())
				.queryOrder(
						new OrderQuery(payment.getGatewayOrderId(), payment.getCreatedAt(), payment.getGatewayTxnId()));
		}
		catch (BusinessException ex) {
			log.warn("Status query of payment {} failed: {}", payment.getId(), ex.getCode());
			payments.saveAndFlush(payment);
			return CallbackOutcome.ERROR;
		}
		return switch (status.state()) {
			case PAID -> settlement.succeeded(payment,
					status.gatewayTxnId() == null ? payment.getGatewayOrderId() : status.gatewayTxnId(),
					status.amountVnd() == null ? -1 : status.amountVnd());
			case FAILED -> settlement.failed(payment, status.failureCode() == null ? "FAILED" : status.failureCode());
			default -> {
				payments.saveAndFlush(payment);
				yield CallbackOutcome.IGNORED;
			}
		};
	}

	private void queryOrExpire(Payment payment, Instant now) {
		CallbackOutcome outcome = queryLocked(payment);
		boolean pastTheEnd = payment.getExpiresAt() != null
				&& !now.isBefore(payment.getExpiresAt().plus(AFTER_LINK_END));
		if (outcome != CallbackOutcome.APPLIED && payment.getStatus() == PaymentStatus.PENDING && pastTheEnd) {
			settlement.expired(payment);
		}
	}

}

package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackEvent;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackReply;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackRequest;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackVerdict;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.Rejected;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.Verified;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGatewayRegistry;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.WebhookEventRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.WebhookEventRepository.StoredCallback;

/**
 * UC-PM-07 (FR-PM-05, NFR-32): a provider callback is stored as it arrived in its own
 * database transaction, checked by the provider's adapter, then applied to the locked
 * payment, and answered in the provider's format. A forged or modified callback changes
 * nothing; a replay is answered as success and changes nothing; a callback whose signed
 * payment time is older than the link plus 5 minutes is not applied directly: the status
 * query decides.
 */
@Service
public class CallbackService {

	static final Duration SIGNED_TIME_TOLERANCE = Duration.ofMinutes(5);

	private static final Logger log = LoggerFactory.getLogger(CallbackService.class);

	private static final String UNKNOWN_EVENT = "UNKNOWN";

	private final PaymentGatewayRegistry gateways;

	private final WebhookEventRepository webhookEvents;

	private final PaymentRepository payments;

	private final PaymentSettlement settlement;

	private final PaymentStatusQuery statusQuery;

	private final TransactionTemplate newTransaction;

	private final Clock clock;

	CallbackService(PaymentGatewayRegistry gateways, WebhookEventRepository webhookEvents, PaymentRepository payments,
			PaymentSettlement settlement, PaymentStatusQuery statusQuery, PlatformTransactionManager transactionManager,
			Clock clock) {
		this.gateways = gateways;
		this.webhookEvents = webhookEvents;
		this.payments = payments;
		this.settlement = settlement;
		this.statusQuery = statusQuery;
		this.newTransaction = new TransactionTemplate(transactionManager);
		this.newTransaction.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
		this.clock = clock;
	}

	/**
	 * @param pathProvider the provider named in the webhook path
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException
	 * {@code PAYMENT_PROVIDER_UNKNOWN}
	 */
	public CallbackReply handle(String pathProvider, CallbackRequest request) {
		PaymentGateway gateway = gateways.forCallback(pathProvider);
		CallbackVerdict verdict = gateway.parseCallback(request);
		boolean allowedSource = request.sourceIp() == null
				|| gateways.isAllowedSource(gateway.provider(), request.sourceIp());
		UUID eventRow = newTransaction.execute(status -> webhookEvents.insert(stored(gateway, request, verdict)));
		if (!(verdict instanceof Verified verified) || !allowedSource) {
			String reason = verdict instanceof Rejected rejected ? rejected.reason() : "SOURCE_NOT_ALLOWED";
			log.warn("Payment callback {} rejected: {} from {}", gateway.provider(), reason, request.sourceIp());
			record(eventRow, null, "REJECTED", reason);
			return gateway.reply(CallbackOutcome.INVALID_SIGNATURE);
		}
		CallbackOutcome outcome = apply(gateway, verified.event(), eventRow);
		log.info("Payment callback {} {} {}", gateway.provider(), verified.event().orderId(), outcome);
		return gateway.reply(outcome);
	}

	private CallbackOutcome apply(PaymentGateway gateway, CallbackEvent event, UUID eventRow) {
		try {
			return newTransaction.execute(status -> applyLocked(gateway, event, eventRow));
		}
		catch (DataIntegrityViolationException ex) {
			record(eventRow, null, "DUPLICATE", "Applied by a concurrent copy");
			return CallbackOutcome.DUPLICATE;
		}
		catch (RuntimeException ex) {
			log.error("Payment callback {} {} failed", gateway.provider(), event.orderId(), ex);
			record(eventRow, null, "ERROR", ex.getClass().getSimpleName());
			return CallbackOutcome.ERROR;
		}
	}

	private CallbackOutcome applyLocked(PaymentGateway gateway, CallbackEvent event, UUID eventRow) {
		Optional<Payment> found = payments.findLockedByGatewayOrderId(event.orderId())
			.filter(payment -> gateway.provider().equals(payment.getProvider()));
		if (found.isEmpty()) {
			webhookEvents.recordOutcome(eventRow, null, "IGNORED", "ORDER_NOT_FOUND", now());
			return CallbackOutcome.ORDER_NOT_FOUND;
		}
		Payment payment = found.get();
		CallbackOutcome outcome;
		String note = null;
		if (event.kind() == CallbackEvent.Kind.PAYMENT_FAILED) {
			outcome = settlement.failed(payment, event.failureCode() == null ? "FAILED" : event.failureCode());
		}
		else if (isStale(payment, event)) {
			outcome = statusQuery.queryLocked(payment);
			note = "STALE_SIGNED_TIME";
		}
		else {
			boolean late = payment.isLateSuccessCandidate();
			outcome = settlement.succeeded(payment, gatewayTxnIdOf(event), event.amountVnd());
			if (late && outcome == CallbackOutcome.IGNORED) {
				note = "LATE_SUCCESS";
			}
		}
		webhookEvents.recordOutcome(eventRow, payment.getId(), resultOf(outcome),
				note != null ? note : outcome == CallbackOutcome.AMOUNT_MISMATCH ? "AMOUNT_MISMATCH" : null, now());
		return outcome;
	}

	/**
	 * NFR-32: a signed payment time older than the link's end plus 5 minutes.
	 */
	private static boolean isStale(Payment payment, CallbackEvent event) {
		Instant paidAt = event.paidAt();
		Instant end = payment.getExpiresAt();
		return paidAt != null && end != null && paidAt.isAfter(end.plus(SIGNED_TIME_TOLERANCE));
	}

	private static String gatewayTxnIdOf(CallbackEvent event) {
		return event.gatewayTxnId() != null ? event.gatewayTxnId() : event.eventId();
	}

	private static String resultOf(CallbackOutcome outcome) {
		return switch (outcome) {
			case APPLIED -> "APPLIED";
			case DUPLICATE -> "DUPLICATE";
			case ERROR -> "ERROR";
			default -> "IGNORED";
		};
	}

	private StoredCallback stored(PaymentGateway gateway, CallbackRequest request, CallbackVerdict verdict) {
		String eventId = switch (verdict) {
			case Verified verified -> verified.event().eventId();
			case Rejected rejected -> rejected.eventId();
		};
		String eventType = verdict instanceof Verified verified ? verified.event().kind().name() : "UNVERIFIED";
		return new StoredCallback(gateway.provider(), eventId == null ? UNKNOWN_EVENT : truncate(eventId, 80),
				eventType, request.rawPayload(), request.headers(), verdict instanceof Verified, request.sourceIp(),
				request.receivedAt());
	}

	private void record(UUID eventRow, @Nullable UUID paymentId, String result, String error) {
		newTransaction
			.executeWithoutResult(status -> webhookEvents.recordOutcome(eventRow, paymentId, result, error, now()));
	}

	private Instant now() {
		return clock.instant();
	}

	private static String truncate(String value, int max) {
		return value.length() <= max ? value : value.substring(0, max);
	}

}

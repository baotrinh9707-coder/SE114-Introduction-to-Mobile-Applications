package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * A full refund of a Safe Payment, price and fee (FR-PM-08), tried through the provider
 * on the {@link RefundSchedule}. Its status reuses the payment's refund states.
 */
@Getter
@Entity
@Table(name = "refunds")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Refund {

	private static final int MAX_ERROR_LENGTH = 200;

	@Id
	private UUID id;

	@Column(name = "payment_id", nullable = false, updatable = false)
	private UUID paymentId;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private UUID transactionId;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private RefundReason reason;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PaymentStatus status;

	@Column(name = "gateway_refund_id")
	private @Nullable String gatewayRefundId;

	@Column(name = "attempt_count", nullable = false)
	private short attemptCount;

	@Column(name = "next_retry_at")
	private @Nullable Instant nextRetryAt;

	@Column(name = "last_error")
	private @Nullable String lastError;

	@Column(name = "requested_by", updatable = false)
	private @Nullable UUID requestedBy;

	@Column(name = "completed_at")
	private @Nullable Instant completedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	/**
	 * The first attempt is due at once.
	 * @param requestedBy the Finance user or moderator, null when automatic
	 */
	public static Refund of(Payment payment, RefundReason reason, @Nullable UUID requestedBy, Instant now) {
		Refund refund = new Refund();
		refund.id = UUID.randomUUID();
		refund.paymentId = payment.getId();
		refund.transactionId = payment.getTransactionId();
		refund.amount = payment.totalAmount();
		refund.reason = Objects.requireNonNull(reason, "reason");
		refund.status = PaymentStatus.REFUND_PENDING;
		refund.requestedBy = requestedBy;
		refund.createdAt = truncated(now);
		refund.updatedAt = refund.createdAt;
		refund.nextRetryAt = refund.createdAt;
		return refund;
	}

	public boolean isPending() {
		return status == PaymentStatus.REFUND_PENDING;
	}

	public boolean isDue(Instant now) {
		Instant due = nextRetryAt;
		return isPending() && due != null && !now.isBefore(due);
	}

	/**
	 * Records the provider's answer: DONE ends the refund, IN_PROGRESS waits without
	 * using an attempt, FAILED uses one and either schedules the next or gives up.
	 */
	public void record(RefundAttempt attempt, Instant now) {
		if (!isPending()) {
			throw statusConflict();
		}
		Instant at = truncated(now);
		updatedAt = at;
		if (attempt.gatewayRefundId() != null) {
			gatewayRefundId = attempt.gatewayRefundId();
		}
		switch (attempt.outcome()) {
			case DONE -> {
				status = PaymentStatus.REFUNDED;
				completedAt = at;
				nextRetryAt = null;
			}
			case IN_PROGRESS -> nextRetryAt = at.plus(RefundSchedule.IN_PROGRESS_RECHECK);
			case FAILED -> fail(attempt.error(), at);
		}
	}

	/**
	 * W08: Finance starts a REFUND_FAILED refund again with a full set of attempts.
	 */
	public void retryByFinance(Instant now) {
		if (status != PaymentStatus.REFUND_FAILED) {
			throw statusConflict();
		}
		status = PaymentStatus.REFUND_PENDING;
		attemptCount = 0;
		updatedAt = truncated(now);
		nextRetryAt = updatedAt;
	}

	private void fail(@Nullable String error, Instant at) {
		attemptCount++;
		lastError = error == null ? null : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH));
		RefundSchedule.nextAttemptAfter(attemptCount, at).ifPresentOrElse(next -> nextRetryAt = next, () -> {
			status = PaymentStatus.REFUND_FAILED;
			nextRetryAt = null;
		});
	}

	private ConflictException statusConflict() {
		return new ConflictException(ErrorCodes.PAYMENT_STATUS_CONFLICT, "The refund is " + status.name() + ".",
				Map.of("status", status.name()));
	}

	private static Instant truncated(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MILLIS);
	}

}

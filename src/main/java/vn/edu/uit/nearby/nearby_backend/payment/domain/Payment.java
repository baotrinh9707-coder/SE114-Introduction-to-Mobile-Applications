package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;

/**
 * A VietQR transfer or a Safe Payment of one transaction (SRS 3.7). Each method checks
 * its row of {@code tab:sm-payment} and changes the state; {@code version} guards
 * concurrent changes and the row lock serialises the callback and the status query. CASH
 * creates no payment.
 */
@Getter
@Entity
@Table(name = "payments")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment {

	/**
	 * {@code failure_code} of a PENDING payment closed because its transaction was
	 * cancelled (UC-PM-05 E6, plan DEC-PM-9).
	 */
	public static final String CANCELLED_WITH_TRANSACTION = "TRANSACTION_CANCELLED";

	private static final Set<PaymentStatus> LATE_SUCCESS = EnumSet.of(PaymentStatus.EXPIRED, PaymentStatus.FAILED);

	@Id
	private UUID id;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private UUID transactionId;

	@Column(name = "payer_id", nullable = false, updatable = false)
	private UUID payerId;

	@Column(name = "payee_id", nullable = false, updatable = false)
	private UUID payeeId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private PaymentMethod method;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PaymentStatus status;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(nullable = false, updatable = false)
	private long fee;

	@Column(updatable = false)
	private @Nullable String provider;

	@Column(name = "gateway_order_id", updatable = false)
	private @Nullable String gatewayOrderId;

	@Column(name = "gateway_txn_id")
	private @Nullable String gatewayTxnId;

	@Column(name = "payment_url")
	private @Nullable String paymentUrl;

	@Column(name = "qr_payload", updatable = false)
	private @Nullable String qrPayload;

	@Column(name = "transfer_memo", updatable = false)
	private @Nullable String transferMemo;

	@Column(name = "payout_account_id", updatable = false)
	private @Nullable UUID payoutAccountId;

	@Column(name = "expires_at")
	private @Nullable Instant expiresAt;

	@Column(name = "succeeded_at")
	private @Nullable Instant succeededAt;

	@Column(name = "confirmed_at")
	private @Nullable Instant confirmedAt;

	@Column(name = "released_at")
	private @Nullable Instant releasedAt;

	@Column(name = "refunded_at")
	private @Nullable Instant refundedAt;

	@Column(name = "failure_code")
	private @Nullable String failureCode;

	@Column(name = "last_status_query_at")
	private @Nullable Instant lastStatusQueryAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	private Payment(UUID transactionId, UUID payerId, UUID payeeId, PaymentMethod method, PaymentStatus status,
			long amount, long fee, Instant now) {
		if (amount <= 0 || fee < 0) {
			throw new IllegalArgumentException("A payment needs a positive amount and a fee of at least 0");
		}
		this.id = UUID.randomUUID();
		this.transactionId = Objects.requireNonNull(transactionId, "transactionId");
		this.payerId = Objects.requireNonNull(payerId, "payerId");
		this.payeeId = Objects.requireNonNull(payeeId, "payeeId");
		this.method = method;
		this.status = status;
		this.amount = amount;
		this.fee = fee;
		this.createdAt = truncated(now);
		this.updatedAt = this.createdAt;
	}

	/**
	 * FR-PM-03: a dynamic VietQR to the seller's account; the platform holds nothing
	 * (BR-10), so the fee is 0.
	 */
	public static Payment issueQr(QrIssue issue, Instant now) {
		Payment payment = new Payment(issue.transactionId(), issue.payerId(), issue.payeeId(),
				PaymentMethod.BANK_TRANSFER_QR, PaymentStatus.QR_ISSUED, issue.amount(), 0, now);
		payment.gatewayOrderId = issue.code().value();
		payment.transferMemo = issue.code().transferMemo();
		payment.qrPayload = issue.qrPayload();
		payment.payoutAccountId = issue.payoutAccountId();
		return payment;
	}

	/**
	 * UC-PM-05 step 3: PENDING until the link expires ({@code payment.link_ttl_minutes}).
	 */
	public static Payment startSafe(SafeStart start, Instant now) {
		Payment payment = new Payment(start.transactionId(), start.payerId(), start.payeeId(),
				PaymentMethod.SAFE_PAYMENT, PaymentStatus.PENDING, start.amount(), start.fee(), now);
		payment.provider = Objects.requireNonNull(start.provider(), "provider");
		payment.gatewayOrderId = start.code().value();
		payment.expiresAt = payment.createdAt.plus(start.linkTtl());
		return payment;
	}

	public long totalAmount() {
		return amount + fee;
	}

	public boolean isParty(UUID userId) {
		return payerId.equals(userId) || payeeId.equals(userId);
	}

	/**
	 * UC-PM-05 step 5: the provider's page for the buyer.
	 */
	public void attachPaymentUrl(String url, Instant now) {
		requireStatus(PaymentStatus.PENDING);
		paymentUrl = Objects.requireNonNull(url, "url");
		touch(now);
	}

	/**
	 * UC-PM-04: the seller saw the transfer arrive.
	 * @throws OperationNotAllowedException {@code ACCESS_DENIED} for the buyer
	 */
	public void confirmReceivedBy(UUID userId, Instant now) {
		if (!payeeId.equals(userId)) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED,
					"Only the seller confirms that the transfer arrived.");
		}
		moveTo(PaymentStatus.CONFIRMED_BY_SELLER, now);
		confirmedAt = updatedAt;
	}

	/**
	 * A QR is void when the transaction ends or the buyer changes the method (FR-PM-01).
	 */
	public void voidQr(Instant now) {
		moveTo(PaymentStatus.VOIDED, now);
	}

	/**
	 * A verified callback or status query reported the money captured (FR-PM-05).
	 */
	public void succeed(String gatewayTransactionId, Instant now) {
		moveTo(PaymentStatus.SUCCEEDED_HELD, now);
		gatewayTxnId = Objects.requireNonNull(gatewayTransactionId, "gatewayTransactionId");
		succeededAt = updatedAt;
	}

	public void fail(String gatewayFailureCode, Instant now) {
		moveTo(PaymentStatus.FAILED, now);
		failureCode = gatewayFailureCode;
	}

	/**
	 * The link ran out without success, or the transaction ended while PENDING; a later
	 * success is refunded automatically (FR-PM-05, UC-PM-05 E5 and E6).
	 */
	public void expire(@Nullable String cause, Instant now) {
		moveTo(PaymentStatus.EXPIRED, now);
		failureCode = cause;
	}

	public boolean isLinkExpired(Instant now) {
		Instant end = expiresAt;
		return status == PaymentStatus.PENDING && end != null && !now.isBefore(end);
	}

	/**
	 * A success that arrived after EXPIRED or FAILED: the money was taken although the
	 * payment no longer stands, so it is recorded here and refunded in full (FR-PM-05,
	 * plan PD-11). The state stays as it is.
	 */
	public void recordLateCapture(String gatewayTransactionId, Instant now) {
		if (!isLateSuccessCandidate()) {
			throw statusConflict();
		}
		gatewayTxnId = Objects.requireNonNull(gatewayTransactionId, "gatewayTransactionId");
		succeededAt = truncated(now);
		touch(now);
	}

	public boolean isLateSuccessCandidate() {
		return method == PaymentMethod.SAFE_PAYMENT && LATE_SUCCESS.contains(status) && gatewayTxnId == null;
	}

	/**
	 * UC-SY-13: released only when the transaction is COMPLETED and no dispute is open
	 * (FR-PM-07, FR-PM-09, BR-11).
	 * @return false when the release has to wait
	 */
	public boolean release(ReleaseCondition condition, Instant now) {
		requireStatus(PaymentStatus.SUCCEEDED_HELD);
		if (!condition.allowsRelease()) {
			return false;
		}
		moveTo(PaymentStatus.RELEASED, now);
		releasedAt = updatedAt;
		return true;
	}

	/**
	 * FR-PM-08: the held money goes back in full.
	 * @throws ConflictException {@code PAYMENT_ALREADY_RELEASED} after the release
	 * (FR-MD-07)
	 */
	public void startRefund(Instant now) {
		if (status == PaymentStatus.RELEASED) {
			throw new ConflictException(ErrorCodes.PAYMENT_ALREADY_RELEASED,
					"The money was already released to the seller.");
		}
		moveTo(PaymentStatus.REFUND_PENDING, now);
	}

	/**
	 * The provider confirmed the refund. A late capture keeps its EXPIRED or FAILED state
	 * and only records the time.
	 */
	public void refundSettled(Instant now) {
		if (status == PaymentStatus.REFUND_PENDING) {
			moveTo(PaymentStatus.REFUNDED, now);
		}
		else {
			touch(now);
		}
		refundedAt = updatedAt;
	}

	public void refundGaveUp(Instant now) {
		if (status == PaymentStatus.REFUND_PENDING) {
			moveTo(PaymentStatus.REFUND_FAILED, now);
		}
	}

	/**
	 * W08 (FR-AD-09): Finance retries a refund that ran out of attempts.
	 */
	public void retryRefund(Instant now) {
		if (status == PaymentStatus.REFUND_FAILED) {
			moveTo(PaymentStatus.REFUND_PENDING, now);
		}
	}

	public void recordStatusQuery(Instant now) {
		lastStatusQueryAt = truncated(now);
		touch(now);
	}

	private void moveTo(PaymentStatus target, Instant now) {
		if (!status.canMoveTo(target)) {
			throw statusConflict();
		}
		status = target;
		touch(now);
	}

	private void requireStatus(PaymentStatus expected) {
		if (status != expected) {
			throw statusConflict();
		}
	}

	private ConflictException statusConflict() {
		return new ConflictException(ErrorCodes.PAYMENT_STATUS_CONFLICT,
				"The payment is " + status.name() + "; reload it.", Map.of("status", status.name()));
	}

	private void touch(Instant now) {
		updatedAt = truncated(now);
	}

	private static Instant truncated(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MILLIS);
	}

	public record QrIssue(UUID transactionId, UUID payerId, UUID payeeId, long amount, PaymentCode code,
			String qrPayload, UUID payoutAccountId) {

	}

	public record SafeStart(UUID transactionId, UUID payerId, UUID payeeId, long amount, long fee, String provider,
			PaymentCode code, Duration linkTtl) {

	}

	/**
	 * What Transaction says at release time (FR-PM-09: an open dispute holds it).
	 */
	public record ReleaseCondition(boolean transactionCompleted, boolean disputeOpen) {

		public boolean allowsRelease() {
			return transactionCompleted && !disputeOpen;
		}

	}

}

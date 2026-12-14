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
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * What the platform owes the seller after a release (FR-PM-07, {@code tab:sm-payout}):
 * the price without the fee, paid by a manual batch that Finance marks paid (R1, plan
 * PD-9). It waits while the seller has no payout account or the 24-hour lock after an
 * account change runs (FR-PM-02).
 */
@Getter
@Entity
@Table(name = "payouts")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payout {

	public static final String MANUAL_BATCH = "MANUAL_BATCH";

	@Id
	private UUID id;

	@Column(name = "payment_id", nullable = false, updatable = false)
	private UUID paymentId;

	@Column(name = "seller_id", nullable = false, updatable = false)
	private UUID sellerId;

	@Column(name = "payout_account_id")
	private @Nullable UUID payoutAccountId;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PayoutStatus status;

	@Column(nullable = false, updatable = false)
	private String channel;

	@Column(name = "batch_ref")
	private @Nullable String batchRef;

	@Column(name = "batched_at")
	private @Nullable Instant batchedAt;

	@Column(name = "scheduled_at", nullable = false)
	private Instant scheduledAt;

	@Column(name = "attempt_count", nullable = false)
	private short attemptCount;

	@Column(name = "failure_reason")
	private @Nullable String failureReason;

	@Column(name = "marked_paid_by")
	private @Nullable UUID markedPaidBy;

	@Column(name = "paid_at")
	private @Nullable Instant paidAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	/**
	 * Created PENDING when the payment is RELEASED.
	 * @param earliest now, or the end of the seller's payout lock when later
	 */
	public static Payout forRelease(UUID paymentId, UUID sellerId, long amount, Instant earliest, Instant now) {
		if (amount <= 0) {
			throw new IllegalArgumentException("A payout needs a positive amount");
		}
		Payout payout = new Payout();
		payout.id = UUID.randomUUID();
		payout.paymentId = Objects.requireNonNull(paymentId, "paymentId");
		payout.sellerId = Objects.requireNonNull(sellerId, "sellerId");
		payout.amount = amount;
		payout.status = PayoutStatus.PENDING;
		payout.channel = MANUAL_BATCH;
		payout.scheduledAt = truncated(earliest.isAfter(now) ? earliest : now);
		payout.createdAt = truncated(now);
		payout.updatedAt = payout.createdAt;
		return payout;
	}

	/**
	 * A PENDING payout may join a batch once it is due, the seller has an account and
	 * that account's 24-hour lock is over (FR-PM-02 acceptance).
	 */
	public boolean isReadyForBatch(@Nullable PayoutAccount account, Instant now) {
		return status == PayoutStatus.PENDING && !now.isBefore(scheduledAt) && account != null
				&& account.isUsableForPayout(now);
	}

	/**
	 * PENDING → PROCESSING: put in a manual batch to the seller's current account.
	 */
	public void addToBatch(String batch, PayoutAccount account, Instant now) {
		if (!isReadyForBatch(account, now)) {
			throw statusConflict();
		}
		moveTo(PayoutStatus.PROCESSING, now);
		batchRef = Objects.requireNonNull(batch, "batch");
		batchedAt = now;
		payoutAccountId = account.getId();
		attemptCount++;
	}

	/**
	 * PROCESSING → PAID: Finance marked the batch paid ({@code PayoutPaid}).
	 */
	public void markPaid(UUID financeUserId, Instant now) {
		moveTo(PayoutStatus.PAID, now);
		markedPaidBy = Objects.requireNonNull(financeUserId, "financeUserId");
		paidAt = updatedAt;
	}

	/**
	 * PROCESSING → FAILED: the bank refused the transfer.
	 */
	public void markFailed(String reason, Instant now) {
		moveTo(PayoutStatus.FAILED, now);
		failureReason = reason;
	}

	/**
	 * FAILED → PENDING: retried, or the seller fixed the account; the next batch takes
	 * the current account.
	 */
	public void retry(Instant now) {
		moveTo(PayoutStatus.PENDING, now);
		batchRef = null;
		batchedAt = null;
		payoutAccountId = null;
	}

	private void moveTo(PayoutStatus target, Instant now) {
		if (!status.canMoveTo(target)) {
			throw statusConflict();
		}
		status = target;
		updatedAt = truncated(now);
	}

	private ConflictException statusConflict() {
		return new ConflictException(ErrorCodes.PAYMENT_STATUS_CONFLICT,
				"The payout is " + status.name() + " and cannot do this now.", Map.of("status", status.name()));
	}

	private static Instant truncated(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MILLIS);
	}

}

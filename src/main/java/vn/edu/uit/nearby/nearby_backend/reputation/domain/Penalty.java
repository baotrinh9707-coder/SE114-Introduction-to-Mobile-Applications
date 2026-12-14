package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;

/**
 * One penalty of FR-RP-07 (plan D2), unique per (kind, source) so an event delivered
 * twice counts once (FR-MD-03 "đúng một lần", FR-RP-09). It counts only while APPLIED
 * (BR-13).
 */
@Getter
@Entity
@Table(name = "reputation_penalties")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Penalty {

	public static final int MAX_REASON_CHARS = 200;

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private PenaltyKind kind;

	@Column(name = "source_id", nullable = false, updatable = false)
	private UUID sourceId;

	@Column(name = "transaction_id", updatable = false)
	private @Nullable UUID transactionId;

	@Column(name = "occurred_at", nullable = false, updatable = false)
	private Instant occurredAt;

	@Column(name = "effective_at", nullable = false, updatable = false)
	private Instant effectiveAt;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private PenaltyStatus status;

	@Column(name = "reversed_at")
	private @Nullable Instant reversedAt;

	private @Nullable String reason;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Version
	private long version;

	private Penalty(PenaltySource source, Instant effectiveAt, Instant now) {
		this.id = UUID.randomUUID();
		this.userId = source.userId();
		this.kind = source.kind();
		this.sourceId = source.sourceId();
		this.transactionId = source.transactionId();
		this.occurredAt = truncated(source.occurredAt());
		this.effectiveAt = truncated(effectiveAt);
		this.createdAt = truncated(now);
		this.status = this.effectiveAt.isAfter(this.createdAt) ? PenaltyStatus.PENDING : PenaltyStatus.APPLIED;
	}

	/**
	 * A confirmed penalty that counts at once: a no-show after its contest window
	 * (FR-TX-11), an upheld report (FR-MD-03).
	 */
	public static Penalty confirmed(PenaltySource source, Instant now) {
		return new Penalty(source, now, now);
	}

	/**
	 * A late cancellation counts only when nobody disputed it within the dispute window
	 * (FR-TX-10, BR-13, plan D3).
	 */
	public static Penalty afterDisputeWindow(PenaltySource source, Duration disputeWindow, Instant now) {
		return new Penalty(source, source.occurredAt().plus(disputeWindow), now);
	}

	/**
	 * @return true when the penalty became APPLIED now
	 */
	public boolean activateIfDue(Instant now) {
		if (status != PenaltyStatus.PENDING || effectiveAt.isAfter(now)) {
			return false;
		}
		status = PenaltyStatus.APPLIED;
		return true;
	}

	/**
	 * FR-RP-11, UC-AD-06 A2: a reversed penalty never counts again.
	 * @return false when already reversed
	 */
	public boolean reverse(String why, Instant now) {
		if (status == PenaltyStatus.REVERSED) {
			return false;
		}
		status = PenaltyStatus.REVERSED;
		reversedAt = truncated(now);
		reason = why.length() > MAX_REASON_CHARS ? why.substring(0, MAX_REASON_CHARS) : why;
		return true;
	}

	public boolean counts() {
		return status == PenaltyStatus.APPLIED;
	}

	private static Instant truncated(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MILLIS);
	}

}

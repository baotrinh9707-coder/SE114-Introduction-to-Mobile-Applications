package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * FR-MD-07 "tranh chấp mở đóng băng ảnh hưởng uy tín" (reading S14): while a dispute is
 * open, the reviews and penalties of its transaction do not count; the release brings
 * them back.
 */
@Getter
@Entity
@Table(name = "reputation_holds")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReputationHold {

	@Id
	@Column(name = "dispute_id")
	private UUID disputeId;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private UUID transactionId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "released_at")
	private @Nullable Instant releasedAt;

	public ReputationHold(UUID disputeId, UUID transactionId, Instant now) {
		this.disputeId = disputeId;
		this.transactionId = transactionId;
		this.createdAt = now.truncatedTo(ChronoUnit.MILLIS);
	}

	/**
	 * @return false when already released
	 */
	public boolean release(Instant now) {
		if (releasedAt != null) {
			return false;
		}
		releasedAt = now.truncatedTo(ChronoUnit.MILLIS);
		return true;
	}

	public boolean isActive() {
		return releasedAt == null;
	}

}

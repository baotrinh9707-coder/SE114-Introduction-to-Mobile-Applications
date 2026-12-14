package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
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
import vn.edu.uit.nearby.nearby_backend.moderation.domain.DecisionReason;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;

/**
 * A WARNING, SUSPENSION or PERMANENT_BAN of a user (FR-MD-05, UC-AD-04). The record lives
 * here; identity applies the account effect of a suspension or ban (plan D1, R8).
 */
@Getter
@Entity
@Table(name = "sanctions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Sanction {

	public static final int MAX_REASON_LENGTH = 500;

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private SanctionType type;

	@Column(name = "duration_days", updatable = false)
	private @Nullable Short durationDays;

	@Column(nullable = false, updatable = false)
	private String reason;

	@Column(name = "report_id", updatable = false)
	private @Nullable UUID reportId;

	@Column(name = "issued_by", nullable = false, updatable = false)
	private UUID issuedBy;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private SanctionStatus status;

	@Column(name = "starts_at", nullable = false, updatable = false)
	private Instant startsAt;

	@Column(name = "ends_at", updatable = false)
	private @Nullable Instant endsAt;

	@Column(name = "lifted_at")
	private @Nullable Instant liftedAt;

	@Column(name = "lifted_by")
	private @Nullable UUID liftedBy;

	@Column(name = "lift_reason")
	private @Nullable String liftReason;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	/**
	 * Starts now; a suspension ends {@code durationDays} later.
	 * @throws OperationNotAllowedException 403 {@code ADMIN_TARGET_FORBIDDEN} when the
	 * moderator sanctions themself (BR-15; another admin is refused by the caller, which
	 * knows the roles)
	 */
	public static Sanction issue(NewSanction request, Instant now) {
		if (request.issuedBy().equals(request.userId())) {
			throw new OperationNotAllowedException(ErrorCodes.ADMIN_TARGET_FORBIDDEN,
					"A moderator cannot sanction their own account.");
		}
		Optional<SuspensionDays> suspension = SuspensionDays.requiredFor(request.type(), request.durationDays());
		Sanction sanction = new Sanction();
		sanction.id = UUID.randomUUID();
		sanction.userId = request.userId();
		sanction.type = request.type();
		sanction.reason = DecisionReason.of(request.reason(), MAX_REASON_LENGTH).text();
		sanction.reportId = request.reportId();
		sanction.issuedBy = request.issuedBy();
		sanction.status = SanctionStatus.ACTIVE;
		sanction.startsAt = now.truncatedTo(ChronoUnit.MILLIS);
		sanction.durationDays = suspension.map(days -> (short) days.days()).orElse(null);
		sanction.endsAt = suspension.map(days -> sanction.startsAt.plus(days.length())).orElse(null);
		sanction.createdAt = sanction.startsAt;
		sanction.updatedAt = sanction.startsAt;
		return sanction;
	}

	public boolean isActive() {
		return status == SanctionStatus.ACTIVE;
	}

	/**
	 * An ACTIVE suspension is due at {@code ends_at} exactly.
	 */
	public boolean isDueToExpireAt(Instant now) {
		Instant end = endsAt;
		return isActive() && end != null && !now.isBefore(end);
	}

	/**
	 * {@code tab:sm-moderation} "ACTIVE → EXPIRED"; safe to call twice (expiry job).
	 * @return whether the status changed
	 */
	public boolean expireIfDue(Instant now) {
		if (!isDueToExpireAt(now)) {
			return false;
		}
		status = SanctionStatus.EXPIRED;
		updatedAt = now;
		return true;
	}

	/**
	 * {@code tab:sm-moderation} "ACTIVE → LIFTED" after an accepted appeal or by a
	 * moderator.
	 * @throws ConflictException 409 {@code SANCTION_STATUS_CONFLICT} unless ACTIVE
	 */
	public void lift(UUID moderatorId, @Nullable String reason, Instant now) {
		if (!isActive()) {
			throw new ConflictException(ErrorCodes.SANCTION_STATUS_CONFLICT, "The sanction is " + status.name() + ".",
					Map.of("status", status.name()));
		}
		liftReason = DecisionReason.of(reason, MAX_REASON_LENGTH).text();
		status = SanctionStatus.LIFTED;
		liftedBy = moderatorId;
		liftedAt = now;
		updatedAt = now;
	}

	public AppealWindow appealWindow(Duration length) {
		return new AppealWindow(startsAt, length);
	}

	/**
	 * Another user's sanction does not exist for the caller (FR-ID-18).
	 * @throws ResourceNotFoundException 404 {@code SANCTION_NOT_FOUND}
	 */
	public void requireOwnedBy(UUID requesterId) {
		if (!userId.equals(requesterId)) {
			throw new ResourceNotFoundException(ErrorCodes.SANCTION_NOT_FOUND, "Sanction not found.");
		}
	}

}

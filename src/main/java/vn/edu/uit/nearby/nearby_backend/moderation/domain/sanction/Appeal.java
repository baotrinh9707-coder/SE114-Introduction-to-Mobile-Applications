package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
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
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealRules.AppealRequest;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;

/**
 * The one appeal of a sanction (FR-MD-06, UC-SP-04, UC-AD-05). It is reviewed by a
 * moderator other than the one who issued the sanction; the database trigger on
 * {@code appeals.reviewed_by} backs the same rule.
 */
@Getter
@Entity
@Table(name = "appeals")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Appeal {

	public static final int MAX_STATEMENT_LENGTH = 1000;

	public static final int MAX_NOTE_LENGTH = 500;

	@Id
	private UUID id;

	@Column(name = "sanction_id", nullable = false, updatable = false)
	private UUID sanctionId;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Column(nullable = false, updatable = false)
	private String statement;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private AppealStatus status;

	@Column(name = "reviewed_by")
	private @Nullable UUID reviewedBy;

	@Column(name = "decision_note")
	private @Nullable String decisionNote;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "decided_at")
	private @Nullable Instant decidedAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	static Appeal submitted(UUID sanctionId, AppealRequest request, Instant now) {
		Appeal appeal = new Appeal();
		appeal.id = UUID.randomUUID();
		appeal.sanctionId = sanctionId;
		appeal.userId = request.userId();
		appeal.statement = requireStatement(request.statement());
		appeal.status = AppealStatus.SUBMITTED;
		appeal.createdAt = now.truncatedTo(ChronoUnit.MILLIS);
		appeal.updatedAt = appeal.createdAt;
		return appeal;
	}

	/**
	 * @throws ConflictException {@code VERSION_CONFLICT} when the moderator acted on an
	 * older version
	 */
	public void requireVersion(long expectedVersion) {
		if (version != expectedVersion) {
			throw new ConflictException(ErrorCodes.VERSION_CONFLICT,
					"The appeal was changed by another moderator; reload and retry.",
					Map.of("currentVersion", version));
		}
	}

	/**
	 * {@code tab:sm-moderation} "SUBMITTED → IN_REVIEW" by another moderator.
	 * @throws OperationNotAllowedException 403 {@code SAME_OPERATOR_FORBIDDEN} for the
	 * sanction's issuer
	 * @throws ConflictException 409 {@code APPEAL_STATUS_CONFLICT} unless SUBMITTED
	 */
	public void claim(UUID reviewerId, Sanction sanction, Instant now) {
		requireIndependentReviewer(reviewerId, sanction);
		requireStatus(AppealStatus.SUBMITTED);
		status = AppealStatus.IN_REVIEW;
		reviewedBy = reviewerId;
		updatedAt = now;
	}

	/**
	 * {@code tab:sm-moderation} "IN_REVIEW → SANCTION_UPHELD / SANCTION_LIFTED"; a lift
	 * lifts the sanction too. The caller restores the account (plan R9).
	 * @throws OperationNotAllowedException 403 {@code SAME_OPERATOR_FORBIDDEN} for the
	 * sanction's issuer
	 * @throws ConflictException 409 {@code APPEAL_STATUS_CONFLICT} unless IN_REVIEW
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * 422 {@code REASON_REQUIRED} without a note
	 */
	public void decide(AppealDecision decision, Sanction sanction, Instant now) {
		requireIndependentReviewer(decision.reviewerId(), sanction);
		requireStatus(AppealStatus.IN_REVIEW);
		String note = DecisionReason.of(decision.note(), MAX_NOTE_LENGTH).text();
		if (decision.outcome() == AppealOutcome.SANCTION_LIFTED) {
			sanction.lift(decision.reviewerId(), note, now);
		}
		status = decision.outcome().status();
		reviewedBy = decision.reviewerId();
		decisionNote = note;
		decidedAt = now;
		updatedAt = now;
	}

	private void requireIndependentReviewer(UUID reviewerId, Sanction sanction) {
		if (!sanction.getId().equals(sanctionId)) {
			throw new IllegalArgumentException("Sanction " + sanction.getId() + " is not the one of appeal " + id);
		}
		if (sanction.getIssuedBy().equals(reviewerId)) {
			throw new OperationNotAllowedException(ErrorCodes.SAME_OPERATOR_FORBIDDEN,
					"The moderator who issued the sanction cannot review its appeal.");
		}
	}

	private void requireStatus(AppealStatus expected) {
		if (status != expected) {
			throw new ConflictException(ErrorCodes.APPEAL_STATUS_CONFLICT, "The appeal is " + status.name() + ".",
					Map.of("status", status.name()));
		}
	}

	private static String requireStatement(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			throw InvalidRequestException.invalidField("statement", "must not be blank");
		}
		String statement = raw.strip();
		if (statement.length() > MAX_STATEMENT_LENGTH) {
			throw InvalidRequestException.invalidField("statement",
					"must be at most " + MAX_STATEMENT_LENGTH + " characters");
		}
		return statement;
	}

	public record AppealDecision(UUID reviewerId, AppealOutcome outcome, @Nullable String note) {

	}

}

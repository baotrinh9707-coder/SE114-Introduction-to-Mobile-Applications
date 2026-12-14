package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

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

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.DecisionReason;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;

/**
 * A dispute about a transaction, review, no-show or payment (FR-MD-07, UC-SP-02/03,
 * UC-AD-06). Every move follows the dispute rows of {@code tab:sm-moderation}. A decision
 * that moves money is stored as a {@link DisputeProposal} and takes effect only when
 * another person approves it (two-person rule, plan D7); moderators and approvers are
 * never a party (UC-AD-06 E2).
 */
@Getter
@Entity
@Table(name = "disputes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Dispute {

	public static final int MAX_NOTE_LENGTH = 1000;

	@Id
	private UUID id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private DisputeType type;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private UUID transactionId;

	@Column(name = "review_id", updatable = false)
	private @Nullable UUID reviewId;

	@Column(name = "appointment_id", updatable = false)
	private @Nullable UUID appointmentId;

	@Column(name = "payment_id", updatable = false)
	private @Nullable UUID paymentId;

	@Column(name = "raised_by", nullable = false, updatable = false)
	private UUID raisedBy;

	@Column(name = "against_user_id", nullable = false, updatable = false)
	private UUID againstUserId;

	@Column(name = "reason_code", nullable = false, updatable = false)
	private String reasonCode;

	@Column(nullable = false, updatable = false)
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private DisputeStatus status;

	@Column(name = "assigned_to")
	private @Nullable UUID assignedTo;

	@Getter(AccessLevel.NONE)
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "resolution_actions")
	private String @Nullable [] resolutionActions;

	@Column(name = "resolution_note")
	private @Nullable String resolutionNote;

	@Column(name = "reputation_reversed", nullable = false)
	private boolean reputationReversed;

	@Column(name = "resolved_by")
	private @Nullable UUID resolvedBy;

	@Getter(AccessLevel.NONE)
	@Enumerated(EnumType.STRING)
	@Column(name = "proposed_outcome")
	private @Nullable DisputeOutcome proposedOutcome;

	@Getter(AccessLevel.NONE)
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "proposed_actions")
	private String @Nullable [] proposedActions;

	@Getter(AccessLevel.NONE)
	@Column(name = "proposed_note")
	private @Nullable String proposedNote;

	@Getter(AccessLevel.NONE)
	@Column(name = "proposed_by")
	private @Nullable UUID proposedBy;

	@Getter(AccessLevel.NONE)
	@Column(name = "proposed_at")
	private @Nullable Instant proposedAt;

	@Column(name = "approved_by")
	private @Nullable UUID approvedBy;

	@Column(name = "approved_at")
	private @Nullable Instant approvedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "resolved_at")
	private @Nullable Instant resolvedAt;

	@Column(name = "withdrawn_at")
	private @Nullable Instant withdrawnAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	/**
	 * UC-SP-02/03: a new OPEN dispute inside its window. The caller has checked that the
	 * opener is a party and that no other dispute is open on the object (plan R11).
	 * @throws ConflictException 409 {@code DISPUTE_WINDOW_CLOSED}
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException 400
	 * {@code VALIDATION_FAILED} for a missing reference, reason code or description
	 */
	public static Dispute open(NewDispute request, DisputeWindow window, Instant now) {
		window.requireOpenAt(now);
		DisputeClaim claim = DisputeClaim.of(request);
		Dispute dispute = new Dispute();
		dispute.id = UUID.randomUUID();
		dispute.type = request.type();
		dispute.transactionId = request.subject().transactionId();
		dispute.reviewId = request.subject().reviewId();
		dispute.appointmentId = request.subject().appointmentId();
		dispute.paymentId = request.subject().paymentId();
		dispute.raisedBy = request.raisedBy();
		dispute.againstUserId = request.againstUserId();
		dispute.reasonCode = claim.reasonCode();
		dispute.description = claim.description();
		dispute.status = DisputeStatus.OPEN;
		dispute.createdAt = now.truncatedTo(ChronoUnit.MILLIS);
		dispute.updatedAt = dispute.createdAt;
		return dispute;
	}

	public boolean isParty(UUID userId) {
		return raisedBy.equals(userId) || againstUserId.equals(userId);
	}

	public DisputeActions resolutionActions() {
		return DisputeActions.fromColumn(resolutionActions);
	}

	public Optional<DisputeProposal> proposal() {
		if (proposedOutcome == null || proposedBy == null || proposedAt == null || proposedNote == null) {
			return Optional.empty();
		}
		return Optional.of(new DisputeProposal(proposedOutcome, DisputeActions.fromColumn(proposedActions),
				proposedNote, proposedBy, proposedAt));
	}

	/**
	 * @throws ConflictException {@code VERSION_CONFLICT} when the actor acted on an older
	 * version (UC-AD-06 E1)
	 */
	public void requireVersion(long expectedVersion) {
		if (version != expectedVersion) {
			throw new ConflictException(ErrorCodes.VERSION_CONFLICT,
					"The dispute was changed by another request; reload and retry.", Map.of("currentVersion", version));
		}
	}

	/**
	 * {@code tab:sm-moderation} "OPEN → WITHDRAWN" by the user who opened it.
	 * @throws OperationNotAllowedException 403 {@code ACCESS_DENIED} for the other party
	 */
	public void withdraw(UUID userId, Instant now) {
		if (!raisedBy.equals(userId)) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED,
					"Only the user who opened the dispute can withdraw it.");
		}
		moveTo(DisputeStatus.WITHDRAWN, now);
		withdrawnAt = now;
	}

	/**
	 * UC-AD-06 step 2: "OPEN → IN_REVIEW".
	 */
	public void claim(UUID moderatorId, Instant now) {
		requireNotParty(moderatorId);
		moveTo(DisputeStatus.IN_REVIEW, now);
		assignedTo = moderatorId;
	}

	/**
	 * UC-AD-06 steps 4–6: without a money action the dispute is resolved now; with one
	 * the decision is stored as a proposal and the dispute stays IN_REVIEW.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * 422 {@code REASON_REQUIRED} (E4), 422 {@code INVALID_DISPUTE_ACTION} (plan R19)
	 * @throws ConflictException 409 {@code DISPUTE_STATUS_CONFLICT} unless IN_REVIEW
	 * without a pending proposal
	 */
	public ResolutionStep resolve(DisputeResolution resolution, Instant now) {
		requireNotParty(resolution.moderatorId());
		requireReviewWithoutProposal();
		String note = DecisionReason.of(resolution.note(), MAX_NOTE_LENGTH).text();
		DisputeActions actions = DisputeActions.forType(type, resolution.actions());
		if (actions.movesMoney()) {
			propose(new DisputeProposal(resolution.outcome(), actions, note, resolution.moderatorId(), now));
			return ResolutionStep.AWAITING_APPROVAL;
		}
		close(resolution.outcome(), actions, note, resolution.moderatorId(), now);
		return ResolutionStep.RESOLVED;
	}

	/**
	 * UC-AD-06 step 7: Finance approves the proposal and the dispute is resolved with it.
	 * @throws OperationNotAllowedException 403 {@code SAME_OPERATOR_FORBIDDEN} for the
	 * proposer or a party (E2)
	 */
	public void approveProposal(UUID approverId, Instant now) {
		DisputeProposal proposal = requireProposalReviewableBy(approverId);
		close(proposal.outcome(), proposal.actions(), proposal.note(), proposal.proposedBy(), now);
		approvedBy = approverId;
		approvedAt = now;
	}

	/**
	 * UC-AD-06 A4: Finance refuses the proposal; the dispute stays IN_REVIEW for the
	 * moderator to decide again. The reason goes to the audit row.
	 * @throws OperationNotAllowedException 403 {@code SAME_OPERATOR_FORBIDDEN} for the
	 * proposer or a party (E2)
	 */
	public void rejectProposal(UUID approverId, @Nullable String reason, Instant now) {
		requireProposalReviewableBy(approverId);
		DecisionReason.of(reason, MAX_NOTE_LENGTH);
		proposedOutcome = null;
		proposedActions = null;
		proposedNote = null;
		proposedBy = null;
		proposedAt = null;
		updatedAt = now;
	}

	/**
	 * FR-RP-11: the penalty or review effect was reversed once.
	 * @return false when it was already reversed
	 */
	public boolean markReputationReversed(Instant now) {
		if (reputationReversed) {
			return false;
		}
		reputationReversed = true;
		updatedAt = now;
		return true;
	}

	private void propose(DisputeProposal proposal) {
		proposedOutcome = proposal.outcome();
		proposedActions = proposal.actions().toColumn();
		proposedNote = proposal.note();
		proposedBy = proposal.proposedBy();
		proposedAt = proposal.proposedAt();
		updatedAt = proposal.proposedAt();
	}

	private void close(DisputeOutcome outcome, DisputeActions actions, String note, UUID decidedBy, Instant now) {
		moveTo(outcome.status(), now);
		resolutionActions = actions.toColumn();
		resolutionNote = note;
		resolvedBy = decidedBy;
		resolvedAt = now;
	}

	private DisputeProposal requireProposalReviewableBy(UUID approverId) {
		DisputeProposal proposal = proposal().filter(pending -> status == DisputeStatus.IN_REVIEW)
			.orElseThrow(() -> statusConflict("No decision is waiting for approval."));
		if (proposal.proposedBy().equals(approverId) || isParty(approverId)) {
			throw sameOperator();
		}
		return proposal;
	}

	private void requireReviewWithoutProposal() {
		if (status != DisputeStatus.IN_REVIEW) {
			throw statusConflict("The dispute is " + status.name() + ".");
		}
		if (proposedBy != null) {
			throw statusConflict("A decision is waiting for Finance approval.");
		}
	}

	private void requireNotParty(UUID operatorId) {
		if (isParty(operatorId)) {
			throw sameOperator();
		}
	}

	private void moveTo(DisputeStatus target, Instant now) {
		if (!status.canMoveTo(target)) {
			throw statusConflict("The dispute is " + status.name() + ".");
		}
		status = target;
		updatedAt = now;
	}

	private ConflictException statusConflict(String message) {
		return new ConflictException(ErrorCodes.DISPUTE_STATUS_CONFLICT, message, Map.of("status", status.name()));
	}

	private static OperationNotAllowedException sameOperator() {
		return new OperationNotAllowedException(ErrorCodes.SAME_OPERATOR_FORBIDDEN,
				"A party, or the moderator who proposed the decision, cannot act on it.");
	}

}

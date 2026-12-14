package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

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

import org.hibernate.annotations.ColumnTransformer;
import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.DecisionReason;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * A user's report of a listing, user, message or review (FR-MD-01) and its handling on
 * W03 (FR-MD-02, UC-AD-02). Every move follows the report rows of
 * {@code tab:sm-moderation}; a decided report refuses every command with 409
 * {@code VERSION_CONFLICT} (SRS state summary). {@code reporter_id} is never shown to the
 * target (plan R3).
 */
@Getter
@Entity
@Table(name = "reports")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Report {

	public static final int MAX_DESCRIPTION_LENGTH = 500;

	public static final int MAX_NOTE_LENGTH = 500;

	/**
	 * {@code resolution_note} of a report the system dismissed because its target was
	 * deleted (plan R6).
	 */
	public static final String TARGET_DELETED_NOTE = "Target deleted";

	@Id
	private UUID id;

	@Column(name = "reporter_id", nullable = false, updatable = false)
	private UUID reporterId;

	@Enumerated(EnumType.STRING)
	@Column(name = "target_type", nullable = false, updatable = false)
	private ReportTargetType targetType;

	@Column(name = "target_id", nullable = false, updatable = false)
	private String targetId;

	@Column(name = "target_user_id", nullable = false, updatable = false)
	private UUID targetUserId;

	@Column(name = "reason_id", nullable = false, updatable = false)
	private short reasonId;

	@Column(updatable = false)
	private @Nullable String description;

	@Getter(AccessLevel.NONE)
	@ColumnTransformer(write = "?::jsonb")
	@Column(name = "evidence_keys", columnDefinition = "jsonb", updatable = false)
	private @Nullable String evidenceKeys;

	@ColumnTransformer(write = "?::jsonb")
	@Column(name = "target_snapshot", columnDefinition = "jsonb", nullable = false, updatable = false)
	private String targetSnapshot;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ReportStatus status;

	@Column(name = "assigned_to")
	private @Nullable UUID assignedTo;

	@Column(name = "handled_by")
	private @Nullable UUID handledBy;

	@Enumerated(EnumType.STRING)
	@Column(name = "action_taken")
	private @Nullable ReportAction actionTaken;

	@Column(name = "resolution_note")
	private @Nullable String resolutionNote;

	@Column(name = "penalty_applied", nullable = false)
	private boolean penaltyApplied;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "handled_at")
	private @Nullable Instant handledAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	/**
	 * UC-SP-01 step 6: a new OPEN report. Limits and duplicates are checked before
	 * ({@link ReportQuota}).
	 * @throws UnprocessableRequestException 422 {@code SELF_REPORT_NOT_ALLOWED} when the
	 * reporter owns or wrote the target (UC-SP-01 E3, plan R1)
	 */
	public static Report open(ReportDraft draft, ReportTarget target, Instant now) {
		if (target.targetUserId().equals(draft.reporterId())) {
			throw new UnprocessableRequestException(ErrorCodes.SELF_REPORT_NOT_ALLOWED,
					"You cannot report your own content or account.");
		}
		Report report = new Report();
		report.id = UUID.randomUUID();
		report.reporterId = draft.reporterId();
		report.targetType = target.type();
		report.targetId = target.targetId();
		report.targetUserId = target.targetUserId();
		report.reasonId = draft.reasonId();
		report.description = descriptionOf(draft.description());
		report.evidenceKeys = draft.evidence().toJson();
		report.targetSnapshot = target.snapshotJson();
		report.status = ReportStatus.OPEN;
		report.createdAt = now.truncatedTo(ChronoUnit.MILLIS);
		report.updatedAt = report.createdAt;
		return report;
	}

	public EvidenceKeys evidence() {
		return EvidenceKeys.fromJson(evidenceKeys);
	}

	/**
	 * @throws ConflictException 409 {@code VERSION_CONFLICT} when the moderator acted on
	 * an older version (UC-AD-02 E1)
	 */
	public void requireVersion(long expectedVersion) {
		if (version != expectedVersion) {
			throw versionConflict();
		}
	}

	/**
	 * UC-AD-02 steps 2–3: "OPEN → IN_REVIEW" with the moderator as assignee.
	 */
	public void claim(UUID moderatorId, Instant now) {
		moveTo(ReportStatus.IN_REVIEW, now);
		assignedTo = moderatorId;
	}

	/**
	 * UC-AD-02 A3: hands an IN_REVIEW report to another moderator; the status stays.
	 */
	public void reassign(UUID moderatorId, Instant now) {
		requireStatus(ReportStatus.IN_REVIEW);
		assignedTo = moderatorId;
		updatedAt = now;
	}

	/**
	 * UC-AD-02 step 7: "IN_REVIEW → UPHELD" with the action to apply. The caller applies
	 * the action and publishes {@code ReportUpheld}.
	 * @throws UnprocessableRequestException 422 {@code REASON_REQUIRED} (E2), 422
	 * {@code INVALID_REPORT_ACTION} when the action does not fit the target (plan R5)
	 */
	public void uphold(ReportDecision decision, ChosenAction action, Instant now) {
		requireStatus(ReportStatus.IN_REVIEW);
		String note = DecisionReason.of(decision.reason(), MAX_NOTE_LENGTH).text();
		action.requireApplicableTo(targetType);
		decide(ReportStatus.UPHELD, action.action(), note, now);
		handledBy = decision.moderatorId();
	}

	/**
	 * UC-AD-02 step 7: "IN_REVIEW → DISMISSED".
	 * @throws UnprocessableRequestException 422 {@code REASON_REQUIRED} (E2)
	 */
	public void dismiss(ReportDecision decision, Instant now) {
		requireStatus(ReportStatus.IN_REVIEW);
		String note = DecisionReason.of(decision.reason(), MAX_NOTE_LENGTH).text();
		decide(ReportStatus.DISMISSED, ReportAction.NONE, note, now);
		handledBy = decision.moderatorId();
	}

	/**
	 * {@code tab:sm-moderation} "OPEN → DISMISSED khi đối tượng bị xoá" (UC-AD-02 A2,
	 * plan R6): by the system, with no moderator. Safe to call twice.
	 * @return whether the report was dismissed now
	 */
	public boolean dismissBecauseTargetDeleted(Instant now) {
		if (status != ReportStatus.OPEN) {
			return false;
		}
		decide(ReportStatus.DISMISSED, ReportAction.NONE, TARGET_DELETED_NOTE, now);
		return true;
	}

	/**
	 * FR-MD-03: the −5 of an upheld report is applied once.
	 * @return false when it was already applied
	 * @throws ConflictException 409 {@code REPORT_STATUS_CONFLICT} unless UPHELD
	 */
	public boolean markPenaltyApplied(Instant now) {
		if (status != ReportStatus.UPHELD) {
			throw statusConflict();
		}
		if (penaltyApplied) {
			return false;
		}
		penaltyApplied = true;
		updatedAt = now;
		return true;
	}

	private void decide(ReportStatus decided, ReportAction action, String note, Instant now) {
		moveTo(decided, now);
		actionTaken = action;
		resolutionNote = note;
		handledAt = now;
	}

	private void moveTo(ReportStatus target, Instant now) {
		if (!status.canMoveTo(target)) {
			throw status.isDecided() ? versionConflict() : statusConflict();
		}
		status = target;
		updatedAt = now;
	}

	private void requireStatus(ReportStatus expected) {
		if (status != expected) {
			throw status.isDecided() ? versionConflict() : statusConflict();
		}
	}

	private ConflictException versionConflict() {
		return new ConflictException(ErrorCodes.VERSION_CONFLICT,
				"The report was changed by another moderator; reload and retry.",
				Map.of("currentVersion", version, "status", status.name()));
	}

	private ConflictException statusConflict() {
		return new ConflictException(ErrorCodes.REPORT_STATUS_CONFLICT, "The report is " + status.name() + ".",
				Map.of("status", status.name()));
	}

	private static @Nullable String descriptionOf(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String description = raw.strip();
		if (description.length() > MAX_DESCRIPTION_LENGTH) {
			throw InvalidRequestException.invalidField("description",
					"must be at most " + MAX_DESCRIPTION_LENGTH + " characters");
		}
		return description;
	}

}

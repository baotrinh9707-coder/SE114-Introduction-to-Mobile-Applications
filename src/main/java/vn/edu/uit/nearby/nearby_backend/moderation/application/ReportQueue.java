package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.listing.ListingModeration;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportDismissed;
import vn.edu.uit.nearby.nearby_backend.moderation.ReportUpheld;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService.SanctionView;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.DecisionReason;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ChosenAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.Report;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.NewSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Sanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SuspensionDays;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.Keyset;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportReasonStore;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportReasonStore.ReportReason;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.CurrentReputation;
import vn.edu.uit.nearby.nearby_backend.reputation.ReputationLookup;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewModeration;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * UC-AD-02 (FR-MD-02, W03): moderators list the reports oldest first, claim one, and
 * uphold it with an action or dismiss it, always with a reason. Each decision is one
 * audit row and one result for the reporter (plan R7, R15); a stale version is 409
 * {@code VERSION_CONFLICT} (E1).
 */
@Service
@Transactional
public class ReportQueue {

	private static final String REPORT_TARGET = "REPORT";

	private static final String STATUS = "status";

	private static final int OTHER_REPORTS_SHOWN = 20;

	private static final int LISTING_REASON_MAX = 200;

	private final ReportRepository reports;

	private final ReportReasonStore reasons;

	private final SanctionService sanctions;

	private final ListingModeration listings;

	private final ReviewModeration reviews;

	private final ReputationLookup reputations;

	private final UserSummaries users;

	private final EvidenceImageService evidence;

	private final AdminAudit audit;

	private final JsonMapper jsonMapper;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	ReportQueue(ReportRepository reports, ReportReasonStore reasons, SanctionService sanctions,
			ListingModeration listings, ReviewModeration reviews, ReputationLookup reputations, UserSummaries users,
			EvidenceImageService evidence, AdminAudit audit, JsonMapper jsonMapper, ApplicationEventPublisher events,
			Clock clock) {
		this.reports = reports;
		this.reasons = reasons;
		this.sanctions = sanctions;
		this.listings = listings;
		this.reviews = reviews;
		this.reputations = reputations;
		this.users = users;
		this.evidence = evidence;
		this.audit = audit;
		this.jsonMapper = jsonMapper;
		this.events = events;
		this.clock = clock;
	}

	public enum ReportOutcome {

		UPHELD, DISMISSED

	}

	/**
	 * W03 filters; null means any.
	 */
	public record QueueFilter(@Nullable ReportStatus status, @Nullable ReportTargetType targetType,
			@Nullable Short reasonId, @Nullable UUID assignedTo) {

	}

	/**
	 * A row of W03. Moderators see the reporter; the target never does (plan R3). The
	 * names come from one batch per page (UI-G3); null for an unknown account.
	 */
	public record QueueItem(UUID id, ReportTargetType targetType, String targetId, UUID targetUserId,
			@Nullable String targetUserName, UUID reporterId, @Nullable String reporterName, String reasonCode,
			String reasonLabel, @Nullable String description, ReportStatus status, @Nullable UUID assignedTo,
			Instant createdAt, long version) {

	}

	/**
	 * The detail of W03 (UC-AD-02 step 3): the snapshot, the photos, earlier reports on
	 * the target, the target user's sanctions and reputation.
	 */
	public record ReportDetail(QueueItem report, Map<String, Object> targetSnapshot, List<String> evidenceUrls,
			@Nullable UUID handledBy, @Nullable ReportAction actionTaken, @Nullable String resolutionNote,
			@Nullable Instant handledAt, boolean penaltyApplied, List<QueueItem> otherReportsOnTarget,
			List<SanctionView> targetUserSanctions, CurrentReputation targetUserReputation) {

	}

	/**
	 * UC-AD-02 step 5.
	 *
	 * @param action for UPHELD; null means NONE
	 * @param durationDays 1, 7 or 30 for SUSPEND, otherwise null
	 */
	public record Decision(UUID moderatorId, long version, ReportOutcome outcome, @Nullable ReportAction action,
			@Nullable Integer durationDays, @Nullable String reason) {

	}

	/**
	 * UC-AD-02 A1: one decision for several reports of the same target.
	 */
	public record BulkDecision(UUID moderatorId, Map<UUID, Long> versionsByReportId, ReportOutcome outcome,
			@Nullable ReportAction action, @Nullable Integer durationDays, @Nullable String reason) {

		public BulkDecision {
			versionsByReportId = Map.copyOf(versionsByReportId);
		}

	}

	@Transactional(readOnly = true)
	public CursorPage<QueueItem> page(QueueFilter filter, @Nullable String cursor, @Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		Keyset after = Keyset.oldestFirst(Cursor.decode(cursor).orElse(null));
		List<Report> fetched = reports.findQueuePage(filter.status(), filter.targetType(), filter.reasonId(),
				filter.assignedTo(), after.at(), after.id(), PageRequest.ofSize(limit + 1));
		Map<Short, ReportReason> catalogue = catalogue();
		Map<UUID, String> names = namesOf(fetched);
		return CursorPage.of(fetched, limit, report -> new Cursor(report.getCreatedAt(), report.getId()))
			.map(report -> itemOf(report, catalogue, names));
	}

	@Transactional(readOnly = true)
	public ReportDetail detail(UUID reportId) {
		return detailOf(reports.findById(reportId).orElseThrow(ReportQueue::notFound));
	}

	/**
	 * UC-AD-02 steps 2–3: OPEN → IN_REVIEW with the moderator as assignee.
	 */
	public ReportDetail claim(UUID moderatorId, UUID reportId, long version) {
		Report report = locked(reportId, version);
		report.claim(moderatorId, clock.instant());
		audit.record(AuditRecord.of(moderatorId, ModerationAuditAction.REPORT_CLAIMED.name(), REPORT_TARGET, reportId)
			.withBefore(Map.of(STATUS, ReportStatus.OPEN.name()))
			.withAfter(Map.of(STATUS, report.getStatus().name(), "assignedTo", moderatorId.toString())));
		return detailOf(reports.saveAndFlush(report));
	}

	/**
	 * UC-AD-02 A3: an IN_REVIEW report moves to another moderator.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * 422 {@code REASON_REQUIRED}
	 */
	public ReportDetail reassign(UUID moderatorId, UUID reportId, long version, UUID assigneeId,
			@Nullable String reason) {
		Report report = locked(reportId, version);
		UUID before = report.getAssignedTo();
		String note = DecisionReason.of(reason, Report.MAX_NOTE_LENGTH).text();
		report.reassign(assigneeId, clock.instant());
		audit
			.record(AuditRecord.of(moderatorId, ModerationAuditAction.REPORT_REASSIGNED.name(), REPORT_TARGET, reportId)
				.withBefore(Map.of("assignedTo", String.valueOf(before)))
				.withAfter(Map.of("assignedTo", assigneeId.toString()))
				.withReason(note));
		return detailOf(reports.saveAndFlush(report));
	}

	/**
	 * UC-AD-02 steps 5–8: the decision, its action, one audit row, the result for the
	 * reporter.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException 409
	 * {@code VERSION_CONFLICT} on a stale version or a decided report (E1)
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * 422 {@code REASON_REQUIRED} (E2), {@code INVALID_REPORT_ACTION} (R5)
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * 403 {@code ADMIN_TARGET_FORBIDDEN} for an account action on staff (A4)
	 */
	public ReportDetail decide(UUID reportId, Decision decision) {
		Report report = locked(reportId, decision.version());
		ChosenAction action = chosenAction(decision.outcome(), decision.action(), decision.durationDays());
		Optional<UUID> sanctionId = decideOne(report, decision.moderatorId(), decision.outcome(), action,
				decision.reason(), true);
		recordDecision(report, decision.moderatorId(), sanctionId);
		return detailOf(reports.saveAndFlush(report));
	}

	/**
	 * UC-AD-02 A1: every report gets the decision and its own audit row; the action
	 * (removal, hiding, sanction) is applied once.
	 * @throws InvalidRequestException {@code VALIDATION_FAILED} when the reports are not
	 * about the same target
	 */
	public List<QueueItem> decideBulk(BulkDecision decision) {
		if (decision.versionsByReportId().isEmpty()) {
			throw InvalidRequestException.invalidField("reports", "must not be empty");
		}
		List<Report> locked = decision.versionsByReportId()
			.entrySet()
			.stream()
			.sorted(Map.Entry.comparingByKey())
			.map(entry -> locked(entry.getKey(), entry.getValue()))
			.toList();
		Set<String> targets = new LinkedHashSet<>();
		locked.forEach(report -> targets.add(report.getTargetType() + ":" + report.getTargetId()));
		if (targets.size() != 1) {
			throw InvalidRequestException.invalidField("reports", "must all be about the same target");
		}
		ChosenAction action = chosenAction(decision.outcome(), decision.action(), decision.durationDays());
		Optional<UUID> sanctionId = Optional.empty();
		boolean first = true;
		for (Report report : locked) {
			Optional<UUID> issued = decideOne(report, decision.moderatorId(), decision.outcome(), action,
					decision.reason(), first);
			sanctionId = issued.isPresent() ? issued : sanctionId;
			recordDecision(report, decision.moderatorId(), sanctionId);
			first = false;
		}
		reports.saveAllAndFlush(locked);
		Map<Short, ReportReason> catalogue = catalogue();
		Map<UUID, String> names = namesOf(locked);
		return locked.stream().map(report -> itemOf(report, catalogue, names)).toList();
	}

	/**
	 * UC-AD-02 A2, plan R6: OPEN reports of a deleted target are dismissed by the system;
	 * safe to call twice.
	 */
	void dismissBecauseTargetDeleted(List<UUID> reportIds) {
		Instant now = clock.instant();
		for (UUID reportId : reportIds) {
			reports.findLockedById(reportId)
				.filter(report -> report.dismissBecauseTargetDeleted(now))
				.ifPresent(report -> {
					audit.record(
							AuditRecord.of(null, ModerationAuditAction.REPORT_DISMISSED.name(), REPORT_TARGET, reportId)
								.withAfter(Map.of(STATUS, report.getStatus().name()))
								.withReason(Report.TARGET_DELETED_NOTE));
					events.publishEvent(new ReportDismissed(reportId, report.getReporterId(),
							report.getTargetType().name(), true, now));
				});
		}
	}

	private Optional<UUID> decideOne(Report report, UUID moderatorId, ReportOutcome outcome, ChosenAction action,
			@Nullable String reason, boolean applyAction) {
		Instant now = clock.instant();
		ReportDecision decision = new ReportDecision(moderatorId, reason);
		if (outcome == ReportOutcome.DISMISSED) {
			report.dismiss(decision, now);
			return Optional.empty();
		}
		report.uphold(decision, action, now);
		return applyAction ? applyAction(report, action, moderatorId) : Optional.empty();
	}

	private Optional<UUID> applyAction(Report report, ChosenAction action, UUID moderatorId) {
		String note = Objects.requireNonNull(report.getResolutionNote());
		switch (action.action()) {
			case REMOVE_LISTING -> listings.remove(UUID.fromString(report.getTargetId()), moderatorId,
					note.length() > LISTING_REASON_MAX ? note.substring(0, LISTING_REASON_MAX) : note);
			case HIDE_REVIEW -> reviews.hide(UUID.fromString(report.getTargetId()), moderatorId, note);
			case WARN, SUSPEND, BAN -> {
				Sanction sanction = sanctions.issueUnaudited(new NewSanction(report.getTargetUserId(),
						action.action().sanctionType().orElseThrow(),
						action.suspension().map(SuspensionDays::days).orElse(null), note, report.getId(), moderatorId));
				return Optional.of(sanction.getId());
			}
			case NONE -> {
			}
		}
		return Optional.empty();
	}

	private void recordDecision(Report report, UUID moderatorId, Optional<UUID> sanctionId) {
		boolean upheld = report.getStatus() == ReportStatus.UPHELD;
		Map<String, Object> after = new HashMap<>();
		after.put(STATUS, report.getStatus().name());
		after.put("action", String.valueOf(report.getActionTaken()));
		sanctionId.ifPresent(id -> after.put("sanctionId", id.toString()));
		audit.record(
				AuditRecord
					.of(moderatorId,
							(upheld ? ModerationAuditAction.REPORT_UPHELD : ModerationAuditAction.REPORT_DISMISSED)
								.name(),
							REPORT_TARGET, report.getId())
					.withBefore(Map.of(STATUS, ReportStatus.IN_REVIEW.name()))
					.withAfter(after)
					.withReason(report.getResolutionNote()));
		Instant now = clock.instant();
		if (upheld) {
			events.publishEvent(new ReportUpheld(report.getId(), report.getReporterId(), report.getTargetType().name(),
					report.getTargetUserId(), String.valueOf(report.getActionTaken()), now));
		}
		else {
			events.publishEvent(new ReportDismissed(report.getId(), report.getReporterId(),
					report.getTargetType().name(), false, now));
		}
	}

	private static ChosenAction chosenAction(ReportOutcome outcome, @Nullable ReportAction action,
			@Nullable Integer durationDays) {
		if (outcome == ReportOutcome.DISMISSED) {
			if (action != null && action != ReportAction.NONE) {
				throw InvalidRequestException.invalidField("action", "a dismissed report takes no action");
			}
			return ChosenAction.of(ReportAction.NONE, durationDays);
		}
		return ChosenAction.of(action == null ? ReportAction.NONE : action, durationDays);
	}

	private Report locked(UUID reportId, long version) {
		Report report = reports.findLockedById(reportId).orElseThrow(ReportQueue::notFound);
		report.requireVersion(version);
		return report;
	}

	private ReportDetail detailOf(Report report) {
		Map<Short, ReportReason> catalogue = catalogue();
		List<Report> otherReports = reports
			.findByTargetTypeAndTargetIdOrderByCreatedAtDesc(report.getTargetType(), report.getTargetId(),
					PageRequest.ofSize(OTHER_REPORTS_SHOWN + 1))
			.stream()
			.filter(other -> !other.getId().equals(report.getId()))
			.limit(OTHER_REPORTS_SHOWN)
			.toList();
		List<Report> shown = new ArrayList<>(otherReports);
		shown.add(report);
		Map<UUID, String> names = namesOf(shown);
		List<QueueItem> others = otherReports.stream().map(other -> itemOf(other, catalogue, names)).toList();
		return new ReportDetail(itemOf(report, catalogue, names), snapshotOf(report),
				report.evidence().keys().stream().map(evidence::linkOf).toList(), report.getHandledBy(),
				report.getActionTaken(), report.getResolutionNote(), report.getHandledAt(), report.isPenaltyApplied(),
				others, sanctions.mine(report.getTargetUserId()), reputations.current(report.getTargetUserId()));
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> snapshotOf(Report report) {
		return jsonMapper.readValue(report.getTargetSnapshot(), Map.class);
	}

	private Map<Short, ReportReason> catalogue() {
		Map<Short, ReportReason> catalogue = new HashMap<>();
		reasons.all().forEach(reason -> catalogue.put(reason.id(), reason));
		return catalogue;
	}

	private Map<UUID, String> namesOf(Collection<Report> page) {
		return users.displayNamesOf(
				page.stream().flatMap(report -> Stream.of(report.getTargetUserId(), report.getReporterId())).toList());
	}

	private static QueueItem itemOf(Report report, Map<Short, ReportReason> catalogue, Map<UUID, String> names) {
		ReportReason reason = catalogue.get(report.getReasonId());
		return new QueueItem(report.getId(), report.getTargetType(), report.getTargetId(), report.getTargetUserId(),
				names.get(report.getTargetUserId()), report.getReporterId(), names.get(report.getReporterId()),
				reason == null ? "OTHER" : reason.code(), reason == null ? "" : reason.label(), report.getDescription(),
				report.getStatus(), report.getAssignedTo(), report.getCreatedAt(), report.getVersion());
	}

	private static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.REPORT_NOT_FOUND, "Report not found.");
	}

}

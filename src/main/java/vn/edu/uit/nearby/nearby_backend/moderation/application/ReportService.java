package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.moderation.ReportCreated;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.EvidenceKeys;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.Report;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportDraft;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportQuota;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTarget;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.Keyset;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportReasonStore;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportReasonStore.ReportReason;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.ReportRepository;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * UC-SP-01 (FR-MD-01, A34): a user reports a listing, user, message or review with a
 * reason, an optional description and up to three photos. The report is anonymous to its
 * target (plan R3).
 */
@Service
@Transactional
public class ReportService {

	private final ReportRepository reports;

	private final ReportReasonStore reasons;

	private final ReportTargets targets;

	private final EvidenceImageService evidence;

	private final ModerationParameters parameters;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	ReportService(ReportRepository reports, ReportReasonStore reasons, ReportTargets targets,
			EvidenceImageService evidence, ModerationParameters parameters, ApplicationEventPublisher events,
			Clock clock) {
		this.reports = reports;
		this.reasons = reasons;
		this.targets = targets;
		this.evidence = evidence;
		this.parameters = parameters;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * What A34 sends (FR-MD-01 "đối tượng, lý do, mô tả, ảnh").
	 *
	 * @param targetId a UUID, or the number of a message
	 * @param evidenceImageIds READY evidence photos of the reporter, at most three
	 */
	public record NewReport(UUID reporterId, ReportTargetType targetType, String targetId, short reasonId,
			@Nullable String description, List<UUID> evidenceImageIds) {

		public NewReport {
			evidenceImageIds = List.copyOf(evidenceImageIds);
		}

	}

	/**
	 * What the reporter sees of their report: never the moderator, never the note.
	 */
	public record MyReportView(UUID id, ReportTargetType targetType, String targetId, String reasonCode, String status,
			Instant createdAt, @Nullable Instant handledAt) {

	}

	/**
	 * A34: the reasons that fit a target type, in catalogue order (plan R20).
	 */
	@Transactional(readOnly = true)
	public List<ReportReason> reasonsFor(ReportTargetType targetType) {
		return reasons.activeFor(targetType);
	}

	/**
	 * UC-SP-01 steps 1–8.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException 404
	 * for a deleted target (E4)
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * 422 {@code SELF_REPORT_NOT_ALLOWED} (E3)
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException 409
	 * {@code REPORT_DUPLICATE} (E1)
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.RateLimitExceededException
	 * 429 {@code RATE_LIMITED} after {@code report.max_per_day} reports (E2)
	 * @throws InvalidRequestException {@code VALIDATION_FAILED} for a reason that does
	 * not fit the target
	 */
	public MyReportView create(NewReport request) {
		Instant now = clock.instant();
		ReportReason reason = reasons.findById(request.reasonId())
			.filter(found -> found.fits(request.targetType()))
			.orElseThrow(() -> InvalidRequestException.invalidField("reasonId",
					"is not a reason for a " + request.targetType().name() + " report"));
		ReportTarget target = targets.resolve(request.targetType(), request.targetId(), request.reporterId());
		ReportQuota quota = parameters.reportQuota();
		quota.requireNotDuplicate(
				reports.findLatestOfReporterOnTarget(request.reporterId(), target.type(), target.targetId()), now);
		quota.requireWithinDailyLimit(
				reports.findCreatedAtOfReporterSince(request.reporterId(), quota.dailyWindowStart(now)), now);
		EvidenceKeys keys = new EvidenceKeys(evidence.usableKeys(request.reporterId(), request.evidenceImageIds(),
				EvidenceKeys.MAX_IMAGES, "evidenceImageIds"));
		Report report = reports.save(Report
			.open(new ReportDraft(request.reporterId(), reason.id(), request.description(), keys), target, now));
		evidence.markAttached(request.evidenceImageIds(), EvidenceImageService.REPORT, report.getId());
		events.publishEvent(new ReportCreated(report.getId(), target.type().name(), target.targetId(),
				target.targetUserId(), report.getCreatedAt()));
		return viewOf(report, reason.code());
	}

	/**
	 * The reporter's reports, newest first, with their status (FR-MD-02 "người báo cáo
	 * nhận kết quả").
	 */
	@Transactional(readOnly = true)
	public CursorPage<MyReportView> mine(UUID reporterId, @Nullable String cursor, @Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		Keyset after = Keyset.newestFirst(Cursor.decode(cursor).orElse(null));
		List<Report> fetched = reports.findOfReporter(reporterId, after.at(), after.id(),
				PageRequest.ofSize(limit + 1));
		return CursorPage.of(fetched, limit, report -> new Cursor(report.getCreatedAt(), report.getId()))
			.map(report -> viewOf(report, reasonCodeOf(report.getReasonId())));
	}

	private String reasonCodeOf(short reasonId) {
		return reasons.findById(reasonId).map(ReportReason::code).orElse("OTHER");
	}

	private static MyReportView viewOf(Report report, String reasonCode) {
		return new MyReportView(report.getId(), report.getTargetType(), report.getTargetId(), reasonCode,
				report.getStatus().name(), report.getCreatedAt(), report.getHandledAt());
	}

}

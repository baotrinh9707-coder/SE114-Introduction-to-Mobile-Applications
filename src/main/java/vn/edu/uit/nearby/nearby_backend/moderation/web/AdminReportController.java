package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.QueueFilter;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.QueueItem;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportQueue.ReportDetail;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.BulkReportDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.Reassign;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.ReportDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.VersionOnly;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * W03 report queue (FR-MD-02, UC-AD-02). Every command writes one audit row per report
 * (FR-AD-03).
 */
@Tag(name = "Admin: reports", description = "Report queue, claim, decide, bulk decide (FR-MD-02, UC-AD-02; W03)")
@RestController
@RequestMapping(ApiPaths.ADMIN_REPORTS)
public class AdminReportController {

	private static final String VERSION_CONFLICT = "VERSION_CONFLICT: currentVersion in the body; reload";

	private final ReportQueue queue;

	public AdminReportController(ReportQueue queue) {
		this.queue = queue;
	}

	@Operation(operationId = "adminListReports",
			summary = "W03: reports oldest first (UC-AD-02 step 1); filter by status, target type, reason, assignee")
	@PreAuthorize(AdminPermissions.REPORTS_MANAGE)
	@GetMapping
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<QueueItem> list(@RequestParam(required = false) @Nullable ReportStatus status,
			@RequestParam(required = false) @Nullable ReportTargetType targetType,
			@RequestParam(required = false) @Nullable Short reasonId,
			@RequestParam(required = false) @Nullable UUID assignedTo,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return queue.page(new QueueFilter(status, targetType, reasonId, assignedTo), cursor, limit);
	}

	@Operation(operationId = "adminGetReport",
			summary = "W03 detail: snapshot, photos, other reports on the target, the target user's sanctions and "
					+ "reputation (UC-AD-02 step 3)")
	@PreAuthorize(AdminPermissions.REPORTS_MANAGE)
	@GetMapping("/{reportId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "REPORT_NOT_FOUND")
	public ReportDetail get(@PathVariable UUID reportId) {
		return queue.detail(reportId);
	}

	@Operation(operationId = "adminClaimReport", summary = "Take an OPEN report: IN_REVIEW, assigned to me (step 2)")
	@PreAuthorize(AdminPermissions.REPORTS_MANAGE)
	@PostMapping("/{reportId}/claim")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "REPORT_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "REPORT_STATUS_CONFLICT: not OPEN (another moderator took it, E4) | " + VERSION_CONFLICT)
	public ReportDetail claim(@PathVariable UUID reportId, @Valid @RequestBody VersionOnly request) {
		return queue.claim(CurrentUser.requireId(), reportId, request.version());
	}

	@Operation(operationId = "adminReassignReport", summary = "Hand an IN_REVIEW report to another moderator (A3)")
	@PreAuthorize(AdminPermissions.REPORTS_MANAGE)
	@PostMapping("/{reportId}/reassign")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "REPORT_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "REPORT_STATUS_CONFLICT: not IN_REVIEW | " + VERSION_CONFLICT)
	public ReportDetail reassign(@PathVariable UUID reportId, @Valid @RequestBody Reassign request) {
		return queue.reassign(CurrentUser.requireId(), reportId, request.version(), request.assigneeId(),
				request.reason());
	}

	@Operation(operationId = "adminDecideReport",
			summary = "UPHELD with an action (REMOVE_LISTING, HIDE_REVIEW, WARN, SUSPEND 1/7/30, BAN) or DISMISSED "
					+ "(UC-AD-02 steps 4-8)")
	@PreAuthorize(AdminPermissions.REPORTS_MANAGE)
	@PostMapping("/{reportId}/decision")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "VALIDATION_FAILED: errors[durationDays] not 1/7/30 or "
					+ "misplaced (R24) | REASON_REQUIRED (E1)")
	@ApiResponse(responseCode = "403", description = "ADMIN_TARGET_FORBIDDEN: the target is staff (BR-15)")
	@ApiResponse(responseCode = "404", description = "REPORT_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "REPORT_STATUS_CONFLICT: not IN_REVIEW or not mine " + "| SANCTION_ALREADY_ACTIVE (R8) | "
					+ VERSION_CONFLICT + " (E2)")
	@ApiResponse(responseCode = "422", description = "INVALID_REPORT_ACTION: the action does not fit the target (R5)")
	public ReportDetail decide(@PathVariable UUID reportId, @Valid @RequestBody ReportDecision request) {
		return queue.decide(reportId, request.toDecision(CurrentUser.requireId()));
	}

	@Operation(operationId = "adminBulkDecideReports",
			summary = "One decision for several IN_REVIEW reports of the same target; the action runs once, one "
					+ "audit row per report (UC-AD-02 A1)")
	@PreAuthorize(AdminPermissions.REPORTS_MANAGE)
	@PostMapping("/bulk-decision")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "VALIDATION_FAILED: reports from different targets | " + "REASON_REQUIRED")
	@ApiResponse(responseCode = "409", description = "REPORT_STATUS_CONFLICT | " + VERSION_CONFLICT)
	@ApiResponse(responseCode = "422", description = "INVALID_REPORT_ACTION")
	public List<QueueItem> decideBulk(@Valid @RequestBody BulkReportDecision request) {
		return queue.decideBulk(request.toDecision(CurrentUser.requireId()));
	}

}

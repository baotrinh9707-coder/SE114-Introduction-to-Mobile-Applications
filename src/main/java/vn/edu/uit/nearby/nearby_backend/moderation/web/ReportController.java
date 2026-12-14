package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.ReportService.MyReportView;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.report.ReportTargetType;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.CreateReport;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * A34 report form (FR-MD-01, UC-SP-01). The reported user never learns who reported (plan
 * R3).
 */
@Tag(name = "Reports", description = "Report a listing, user, message or review (FR-MD-01, UC-SP-01; A34)")
@RestController
public class ReportController {

	private final ReportService reports;

	public ReportController(ReportService reports) {
		this.reports = reports;
	}

	/**
	 * One reason of A34.
	 */
	public record ReportReasonView(short id, String code, String label) {

	}

	@Operation(operationId = "listReportReasons",
			summary = "A34: the active reasons that fit the target type, in catalogue order (plan R20)")
	@GetMapping(ApiPaths.REPORT_REASONS)
	public List<ReportReasonView> reasons(@RequestParam ReportTargetType targetType) {
		return reports.reasonsFor(targetType)
			.stream()
			.map(reason -> new ReportReasonView(reason.id(), reason.code(), reason.label()))
			.toList();
	}

	@Operation(operationId = "createReport",
			summary = "Send a report; it waits OPEN in the moderation queue (UC-SP-01 steps 1-8)")
	@PostMapping(ApiPaths.REPORTS_BASE)
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "400",
			description = "VALIDATION_FAILED: errors[reasonId] when the reason does not "
					+ "fit the target type, errors[description] over 500, more than 3 photos")
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: account not ACTIVE")
	@ApiResponse(responseCode = "404",
			description = "LISTING_NOT_FOUND | USER_NOT_FOUND | CONVERSATION_NOT_FOUND "
					+ "(message of a conversation the caller is not in) | REVIEW_NOT_FOUND (E1)")
	@ApiResponse(responseCode = "409",
			description = "REPORT_DUPLICATE: same target within report.duplicate_window_hours = 24 (E4)")
	@ApiResponse(responseCode = "422",
			description = "SELF_REPORT_NOT_ALLOWED: one's own listing, account, message "
					+ "or a review one wrote (E3) | IMAGE_INVALID: a photo is not the caller's READY photo")
	@ApiResponse(responseCode = "429",
			description = "RATE_LIMITED: report.max_per_day = 10 in a rolling 24 h; Retry-After (E2)")
	public MyReportView create(@Valid @RequestBody CreateReport request) {
		return reports.create(request.toNewReport(CurrentUser.requireId()));
	}

	@Operation(operationId = "listMyReports",
			summary = "My reports, newest first, with their status only (FR-MD-01 \"người báo cáo chỉ thấy trạng thái\")")
	@GetMapping(ApiPaths.MY_REPORTS)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<MyReportView> mine(@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return reports.mine(CurrentUser.requireId(), cursor, limit);
	}

}

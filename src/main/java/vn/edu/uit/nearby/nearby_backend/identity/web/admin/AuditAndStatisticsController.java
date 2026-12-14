package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsGranularity;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminAuditService;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AuditEntryView;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StatisticsService;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StatisticsService.StatisticsReport;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditLogFilter;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * W15 audit log (UC-AD-16, FR-AD-03; SUPER_ADMIN) and W02 statistics (UC-AD-15, FR-AD-04;
 * every role reads). Reads write no audit row.
 */
@Tag(name = "Admin: audit and statistics", description = "Audit log search (W15) and dashboard figures (W02)")
@RestController
public class AuditAndStatisticsController {

	private final AdminAuditService audit;

	private final StatisticsService statistics;

	public AuditAndStatisticsController(AdminAuditService audit, StatisticsService statistics) {
		this.audit = audit;
		this.statistics = statistics;
	}

	@Operation(operationId = "adminSearchAuditLog",
			summary = "Audit rows newest first, by actor, action, target and time range (UC-AD-16)")
	@PreAuthorize(AdminPermissions.AUDIT_READ)
	@GetMapping(ApiPaths.ADMIN_AUDIT_LOG)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR | VALIDATION_FAILED: malformed actorId or time")
	public CursorPage<AuditEntryView> searchAuditLog(@RequestParam(required = false) @Nullable UUID actorId,
			@RequestParam(required = false) @Nullable String action,
			@RequestParam(required = false) @Nullable String targetType,
			@RequestParam(required = false) @Nullable String targetId,
			@Parameter(description = "Inclusive, ISO-8601 instant") @RequestParam(
					required = false) @Nullable Instant from,
			@Parameter(description = "Exclusive, ISO-8601 instant") @RequestParam(
					required = false) @Nullable Instant to,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return audit.search(new AuditLogFilter(actorId, action, targetType, targetId, from, to), cursor, limit);
	}

	@Operation(operationId = "adminGetStatistics",
			summary = "DAU, new users, listings, transactions by status, GMV by method, verification rate, reports "
					+ "(UC-AD-15)")
	@PreAuthorize(AdminPermissions.STATISTICS_READ)
	@GetMapping(ApiPaths.ADMIN_STATISTICS)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "INVALID_STATISTICS_RANGE: from after to or more than 366 days | VALIDATION_FAILED")
	public StatisticsReport statistics(
			@Parameter(description = "First day, Vietnam time",
					example = "2026-11-01") @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@Parameter(description = "Last day, inclusive",
					example = "2026-11-30") @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(defaultValue = "DAY") StatisticsGranularity granularity) {
		return statistics.report(new StatisticsWindow(from, to, granularity));
	}

}

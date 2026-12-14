package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import vn.edu.uit.nearby.nearby_backend.moderation.application.AppealService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.AppealService.AppealDetail;
import vn.edu.uit.nearby.nearby_backend.moderation.application.AppealService.AppealView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService.AdminSanctionView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService.SanctionView;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.AppealDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.IssueSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.ReasonOnly;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.VersionOnly;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * W06 sanctions and appeals (FR-MD-05, FR-MD-06, UC-AD-04, UC-AD-05). Replaces the
 * retired {@code /admin/users/{id}/lock|suspend|unlock} (plan D1).
 */
@Tag(name = "Admin: sanctions and appeals",
		description = "Warn, suspend 1/7/30 days, ban, lift; review appeals (FR-MD-05/06, UC-AD-04/05; W06)")
@RestController
public class AdminSanctionController {

	private final SanctionService sanctions;

	private final AppealService appeals;

	public AdminSanctionController(SanctionService sanctions, AppealService appeals) {
		this.sanctions = sanctions;
		this.appeals = appeals;
	}

	@Operation(operationId = "adminIssueSanction",
			summary = "Warn, suspend or ban; a suspension or ban ends every session at once (UC-AD-04, BR-14)")
	@PreAuthorize(AdminPermissions.SANCTIONS_MANAGE)
	@PostMapping(ApiPaths.ADMIN_SANCTIONS)
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "400",
			description = "VALIDATION_FAILED: errors[durationDays] not 1/7/30 or misplaced (R24) | REASON_REQUIRED")
	@ApiResponse(responseCode = "403", description = "ADMIN_TARGET_FORBIDDEN: staff or oneself (BR-15)")
	@ApiResponse(responseCode = "404", description = "USER_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "SANCTION_ALREADY_ACTIVE: an ACTIVE suspension or ban (R8)")
	public SanctionView issue(@Valid @RequestBody IssueSanction request) {
		return sanctions.issue(request.toNewSanction(CurrentUser.requireId()));
	}

	@Operation(operationId = "adminListSanctions", summary = "W06: sanctions newest first; filter by status, user")
	@PreAuthorize(AdminPermissions.SANCTIONS_MANAGE)
	@GetMapping(ApiPaths.ADMIN_SANCTIONS)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<AdminSanctionView> list(@RequestParam(required = false) @Nullable SanctionStatus status,
			@RequestParam(required = false) @Nullable UUID userId,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return sanctions.page(status, userId, cursor, limit);
	}

	@Operation(operationId = "adminLiftSanction",
			summary = "Lift an ACTIVE sanction; the account is ACTIVE again (tab:sm-moderation ACTIVE → LIFTED)")
	@PreAuthorize(AdminPermissions.SANCTIONS_MANAGE)
	@PostMapping(ApiPaths.ADMIN_SANCTIONS + "/{sanctionId}/lift")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "REASON_REQUIRED")
	@ApiResponse(responseCode = "404", description = "SANCTION_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "SANCTION_STATUS_CONFLICT: not ACTIVE")
	public SanctionView lift(@PathVariable UUID sanctionId, @Valid @RequestBody ReasonOnly request) {
		return sanctions.lift(CurrentUser.requireId(), sanctionId, request.reason());
	}

	@Operation(operationId = "adminListAppeals", summary = "W06 appeals, oldest first; filter by status")
	@PreAuthorize(AdminPermissions.SANCTIONS_MANAGE)
	@GetMapping(ApiPaths.ADMIN_APPEALS)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<AppealView> appeals(@RequestParam(required = false) @Nullable AppealStatus status,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return appeals.page(status, cursor, limit);
	}

	@Operation(operationId = "adminGetAppeal", summary = "An appeal with the sanction it is about")
	@PreAuthorize(AdminPermissions.SANCTIONS_MANAGE)
	@GetMapping(ApiPaths.ADMIN_APPEALS + "/{appealId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "APPEAL_NOT_FOUND")
	public AppealDetail appeal(@PathVariable UUID appealId) {
		return appeals.detail(appealId);
	}

	@Operation(operationId = "adminClaimAppeal",
			summary = "Take a SUBMITTED appeal; never the moderator who issued the sanction (UC-AD-05)")
	@PreAuthorize(AdminPermissions.SANCTIONS_MANAGE)
	@PostMapping(ApiPaths.ADMIN_APPEALS + "/{appealId}/claim")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "SAME_OPERATOR_FORBIDDEN: issued the sanction")
	@ApiResponse(responseCode = "404", description = "APPEAL_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "APPEAL_STATUS_CONFLICT | VERSION_CONFLICT")
	public AppealDetail claimAppeal(@PathVariable UUID appealId, @Valid @RequestBody VersionOnly request) {
		return appeals.claim(CurrentUser.requireId(), appealId, request.version());
	}

	@Operation(operationId = "adminDecideAppeal",
			summary = "SANCTION_UPHELD keeps it; SANCTION_LIFTED lifts it and restores the account (UC-AD-05)")
	@PreAuthorize(AdminPermissions.SANCTIONS_MANAGE)
	@PostMapping(ApiPaths.ADMIN_APPEALS + "/{appealId}/decision")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "REASON_REQUIRED: note blank")
	@ApiResponse(responseCode = "403", description = "SAME_OPERATOR_FORBIDDEN: not the reviewer")
	@ApiResponse(responseCode = "404", description = "APPEAL_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "APPEAL_STATUS_CONFLICT: not IN_REVIEW | VERSION_CONFLICT")
	public AppealDetail decideAppeal(@PathVariable UUID appealId, @Valid @RequestBody AppealDecision request) {
		return appeals.decide(CurrentUser.requireId(), appealId, request.version(), request.outcome(), request.note());
	}

}

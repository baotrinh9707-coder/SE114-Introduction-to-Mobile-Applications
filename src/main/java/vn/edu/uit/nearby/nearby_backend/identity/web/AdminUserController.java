package vn.edu.uit.nearby.nearby_backend.identity.web;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.UserAdministrationService;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.UserSearchCriteria;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountStatus;
import vn.edu.uit.nearby.nearby_backend.identity.web.dto.AdminUserResponse;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

@Tag(name = "Admin: users",
		description = "Find accounts (W05). Sanctions moved to /admin/sanctions (moderation plan D1)")
@RestController
@RequestMapping(ApiPaths.ADMIN_USERS_BASE)
public class AdminUserController {

	private final UserAdministrationService administrationService;

	public AdminUserController(UserAdministrationService administrationService) {
		this.administrationService = administrationService;
	}

	@Operation(summary = "Search accounts by phone, email or display name, newest first (W05)")
	@PreAuthorize(AdminPermissions.USER_360_VIEW)
	@GetMapping
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<AdminUserResponse> searchUsers(@RequestParam(required = false) @Nullable String query,
			@RequestParam(required = false) @Nullable AccountStatus status,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return administrationService.searchUsers(new UserSearchCriteria(query, status, cursor, limit))
			.map(AdminUserResponse::from);
	}

	@Operation(summary = "Get one account (W05)")
	@PreAuthorize(AdminPermissions.USER_360_VIEW)
	@GetMapping("/{userId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "USER_NOT_FOUND")
	public AdminUserResponse getUser(@PathVariable UUID userId) {
		return AdminUserResponse.from(administrationService.getUser(userId));
	}

}

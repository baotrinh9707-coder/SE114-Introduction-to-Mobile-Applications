package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.moderation.application.User360Service;
import vn.edu.uit.nearby.nearby_backend.moderation.application.User360Service.User360;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;

/**
 * W05 User 360 (FR-MD-09, UC-AD-07).
 */
@Tag(name = "Admin: User 360", description = "Everything about one account in one view (FR-MD-09, UC-AD-07; W05)")
@RestController
public class AdminUser360Controller {

	private final User360Service user360;

	public AdminUser360Controller(User360Service user360) {
		this.user360 = user360;
	}

	@Operation(operationId = "adminGetUser360",
			summary = "Profile, reputation, sanctions, reports by and about, recent trades, disputes, area "
					+ "verifications with device signals (exact point gone after 90 days, BR-05); audited")
	@PreAuthorize(AdminPermissions.USER_360_VIEW)
	@GetMapping(ApiPaths.ADMIN_USER_360)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "USER_NOT_FOUND")
	public User360 get(@PathVariable UUID userId) {
		return user360.open(CurrentUser.requireId(), userId);
	}

}

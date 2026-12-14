package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StaffAccountService;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StaffAccountService.StaffAssignee;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;

/**
 * UI-G2: the reassign dialogs of W03 (UC-AD-02 A3) and W07 need the moderators by name,
 * while the full staff list (W16) stays SUPER_ADMIN only.
 */
@Tag(name = "Admin: staff", description = "Admin accounts and Admin Console roles (FR-AD-02; W16)")
@RestController
public class StaffAssigneeController {

	private final StaffAccountService staff;

	public StaffAssigneeController(StaffAccountService staff) {
		this.staff = staff;
	}

	@Operation(operationId = "adminListAssignees",
			summary = "Active staff who can take a report or a dispute (MODERATOR, SUPER_ADMIN): id and name, by name")
	@GetMapping(ApiPaths.ADMIN_STAFF_ASSIGNEES)
	@PreAuthorize(AdminPermissions.ASSIGNEES_READ)
	public List<StaffAssignee> assignees() {
		return staff.assignees();
	}

}

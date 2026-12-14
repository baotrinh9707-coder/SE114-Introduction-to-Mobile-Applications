package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StaffAccountService;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StaffAccountService.CreateStaffCommand;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StaffView;
import vn.edu.uit.nearby.nearby_backend.identity.web.admin.StaffRequests.CreateStaffRequest;
import vn.edu.uit.nearby.nearby_backend.identity.web.admin.StaffRequests.StaffDisableRequest;
import vn.edu.uit.nearby.nearby_backend.identity.web.admin.StaffRequests.StaffRolesRequest;
import vn.edu.uit.nearby.nearby_backend.identity.web.admin.StaffRequests.StaffTotpResetRequest;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;

/**
 * W16 admin accounts and roles (UC-AD-17, FR-AD-02): SUPER_ADMIN only. Every command
 * writes one audit row.
 */
@Tag(name = "Admin: staff", description = "Admin accounts and Admin Console roles (FR-AD-02; W16)")
@RestController
@RequestMapping(ApiPaths.ADMIN_STAFF)
@PreAuthorize(AdminPermissions.STAFF_MANAGE)
public class StaffController {

	private final StaffAccountService staff;

	public StaffController(StaffAccountService staff) {
		this.staff = staff;
	}

	@Operation(operationId = "adminListStaff", summary = "Every admin account with its roles, oldest first")
	@GetMapping
	public List<StaffView> list() {
		return staff.list();
	}

	@Operation(operationId = "adminCreateStaff",
			summary = "Create an admin account; it enrols TOTP and changes the password at the first sign-in")
	@PostMapping
	@ApiResponse(responseCode = "201", description = "Created; Location points to the staff list")
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED | INVALID_EMAIL | WEAK_PASSWORD (violations)")
	@ApiResponse(responseCode = "409", description = "EMAIL_UNAVAILABLE: another account uses the address")
	public ResponseEntity<StaffView> create(@Valid @RequestBody CreateStaffRequest request) {
		StaffView created = staff.create(new CreateStaffCommand(CurrentUser.requireId(), request.email(),
				request.displayName(), request.temporaryPassword(), request.roles()));
		return ResponseEntity.created(URI.create(ApiPaths.ADMIN_STAFF + "/" + created.id())).body(created);
	}

	@Operation(operationId = "adminChangeStaffRoles",
			summary = "Replace the roles; the account's admin-web sessions end (plan R17)")
	@PutMapping("/{staffId}/roles")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "STAFF_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "LAST_SUPER_ADMIN: the last active SUPER_ADMIN keeps the role")
	public StaffView changeRoles(@PathVariable UUID staffId, @Valid @RequestBody StaffRolesRequest request) {
		return staff.changeRoles(CurrentUser.requireId(), staffId, request.roles());
	}

	@Operation(operationId = "adminDisableStaff", summary = "Disable an admin account; its sessions end")
	@PostMapping("/{staffId}/disable")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "STAFF_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "STAFF_STATUS_CONFLICT: not ACTIVE | LAST_SUPER_ADMIN: the last active SUPER_ADMIN")
	public StaffView disable(@PathVariable UUID staffId, @Valid @RequestBody StaffDisableRequest request) {
		return staff.disable(CurrentUser.requireId(), staffId, request.reason());
	}

	@Operation(operationId = "adminResetStaffTotp",
			summary = "Forget the authenticator; the next sign-in enrols a new one, sessions end")
	@PostMapping("/{staffId}/reset-totp")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "STAFF_NOT_FOUND")
	public StaffView resetTotp(@PathVariable UUID staffId, @Valid @RequestBody StaffTotpResetRequest request) {
		return staff.resetTotp(CurrentUser.requireId(), staffId, request.reason());
	}

}

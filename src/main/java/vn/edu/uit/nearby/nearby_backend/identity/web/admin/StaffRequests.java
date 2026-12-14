package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

/**
 * Request bodies of W16 (UC-AD-17).
 */
final class StaffRequests {

	private StaffRequests() {
	}

	record CreateStaffRequest(@Schema(example = "moderator@example.com") @NotBlank @Email @Size(max = 254) String email,
			@Schema(example = "Moderator One") @NotBlank @Size(min = 2, max = 30) String displayName,
			@Schema(description = "Given to the new colleague out of band; changed at the first sign-in",
					example = "TempPass123") @NotBlank @Size(max = 200) String temporaryPassword,
			@Schema(description = "At least one role of tab:perm-admin") @NotEmpty Set<AdminRole> roles) {

	}

	record StaffRolesRequest(@Schema(description = "The complete new set of roles") @NotEmpty Set<AdminRole> roles) {

	}

	record StaffDisableRequest(@Schema(description = "Stored in the audit log",
			example = "Left the company") @NotBlank @Size(max = 500) String reason) {

	}

	record StaffTotpResetRequest(@Schema(description = "Stored in the audit log",
			example = "Lost phone") @Size(max = 500) @Nullable String reason) {

	}

}

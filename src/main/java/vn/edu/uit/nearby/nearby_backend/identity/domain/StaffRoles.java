package vn.edu.uit.nearby.nearby_backend.identity.domain;

import java.util.EnumSet;
import java.util.Set;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

/**
 * The Admin Console roles of one staff account (FR-AD-02, W16): at least one, each from
 * {@code tab:perm-admin}.
 */
public record StaffRoles(Set<AdminRole> roles) {

	public StaffRoles {
		if (roles == null || roles.isEmpty()) {
			throw InvalidRequestException.invalidField("roles", "A staff account needs at least one role.");
		}
		roles = Set.copyOf(EnumSet.copyOf(roles));
	}

	public boolean isSuperAdmin() {
		return roles.contains(AdminRole.SUPER_ADMIN);
	}

	/**
	 * Refuses to take SUPER_ADMIN from the last account that can still use it (FR-AD-02:
	 * "Gỡ SUPER_ADMIN cuối cùng: 409").
	 * @param currentRoles the account's roles now
	 * @param keepsSuperAdmin whether the account is still an active SUPER_ADMIN
	 * afterwards
	 * @param activeSuperAdmins active SUPER_ADMIN accounts now, the account included
	 * @throws ConflictException {@code LAST_SUPER_ADMIN}
	 */
	public static void ensureSuperAdminRemains(Set<AdminRole> currentRoles, boolean keepsSuperAdmin,
			long activeSuperAdmins) {
		boolean losesSuperAdmin = currentRoles.contains(AdminRole.SUPER_ADMIN) && !keepsSuperAdmin;
		if (losesSuperAdmin && activeSuperAdmins <= 1) {
			throw new ConflictException(ErrorCodes.LAST_SUPER_ADMIN,
					"The last active SUPER_ADMIN cannot lose the role or be disabled.");
		}
	}

}

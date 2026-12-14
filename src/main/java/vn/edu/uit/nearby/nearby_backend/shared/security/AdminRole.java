package vn.edu.uit.nearby.nearby_backend.shared.security;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * Admin Console roles of {@code user_roles} with the permission matrix of
 * {@code tab:perm-admin} (FR-AD-02: "ma trận quyền là mã"). Only R1 screen groups carry a
 * permission; SUPPORT's own screens (W13, W14) are R2, so it reads the dashboard only.
 */
public enum AdminRole {

	MODERATOR(EnumSet.of(AdminPermission.STATISTICS_READ, AdminPermission.REPORTS_MANAGE, AdminPermission.USER_360_VIEW,
			AdminPermission.SANCTIONS_MANAGE, AdminPermission.DISPUTES_DECIDE)),

	FINANCE(EnumSet.of(AdminPermission.STATISTICS_READ, AdminPermission.DISPUTES_APPROVE_MONEY,
			AdminPermission.FINANCE_OPERATE)),

	SUPPORT(EnumSet.of(AdminPermission.STATISTICS_READ)),

	SUPER_ADMIN(EnumSet.allOf(AdminPermission.class));

	private final Set<AdminPermission> permissions;

	AdminRole(EnumSet<AdminPermission> permissions) {
		this.permissions = Set.copyOf(permissions);
	}

	public Set<AdminPermission> permissions() {
		return permissions;
	}

	public boolean grants(AdminPermission permission) {
		return permissions.contains(permission);
	}

	public static Set<AdminPermission> permissionsOf(Collection<AdminRole> roles) {
		EnumSet<AdminPermission> granted = EnumSet.noneOf(AdminPermission.class);
		roles.forEach(role -> granted.addAll(role.permissions));
		return granted;
	}

}

package vn.edu.uit.nearby.nearby_backend.shared.security;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * {@code @PreAuthorize} expressions of the Admin Console permissions; every handler under
 * {@code /api/v1/admin/**} outside {@code /admin/auth/**} carries one of them (plan A3,
 * {@code AdminEndpointCoverageTests}). The expression only checks the permission: the
 * admin-web session itself (client ADMIN_WEB, TOTP passed) is enforced for the whole path
 * by {@link AdminSessionAuthorizationManager}.
 */
public final class AdminPermissions {

	private static final String HAS_AUTHORITY = "hasAuthority('" + AdminPermission.AUTHORITY_PREFIX;

	private static final String END = "')";

	public static final String STATISTICS_READ = HAS_AUTHORITY + "STATISTICS_READ" + END;

	public static final String REPORTS_MANAGE = HAS_AUTHORITY + "REPORTS_MANAGE" + END;

	public static final String USER_360_VIEW = HAS_AUTHORITY + "USER_360_VIEW" + END;

	public static final String SANCTIONS_MANAGE = HAS_AUTHORITY + "SANCTIONS_MANAGE" + END;

	public static final String DISPUTES_DECIDE = HAS_AUTHORITY + "DISPUTES_DECIDE" + END;

	public static final String DISPUTES_APPROVE_MONEY = HAS_AUTHORITY + "DISPUTES_APPROVE_MONEY" + END;

	public static final String FINANCE_OPERATE = HAS_AUTHORITY + "FINANCE_OPERATE" + END;

	public static final String AUDIT_READ = HAS_AUTHORITY + "AUDIT_READ" + END;

	public static final String STAFF_MANAGE = HAS_AUTHORITY + "STAFF_MANAGE" + END;

	/**
	 * W07 reads: the moderator decides, Finance acts on money ("Hành động tiền",
	 * tab:perm-admin), so both see the queue and the detail.
	 */
	public static final String DISPUTES_READ = DISPUTES_DECIDE + " or " + DISPUTES_APPROVE_MONEY;

	/**
	 * UI-G2: whoever reassigns a report (W03) or a dispute (W07) reads the assignees.
	 */
	public static final String ASSIGNEES_READ = REPORTS_MANAGE + " or " + DISPUTES_DECIDE;

	private AdminPermissions() {
	}

	/**
	 * Every expression an admin handler may carry: one per permission, plus the named
	 * combinations above.
	 */
	public static Set<String> expressions() {
		Set<String> expressions = new HashSet<>();
		Arrays.stream(AdminPermission.values()).map(AdminPermissions::expressionFor).forEach(expressions::add);
		expressions.add(DISPUTES_READ);
		expressions.add(ASSIGNEES_READ);
		return Set.copyOf(expressions);
	}

	public static String expressionFor(AdminPermission permission) {
		return HAS_AUTHORITY + permission.name() + END;
	}

}

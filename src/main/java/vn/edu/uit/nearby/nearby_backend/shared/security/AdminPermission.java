package vn.edu.uit.nearby.nearby_backend.shared.security;

/**
 * What an Admin Console endpoint group needs, one value per R1 screen group of the access
 * matrix {@code tab:perm-admin} (FR-AD-02). A signed-in admin-web session carries the
 * permissions of its roles as authorities {@code PERM_<name>}.
 */
public enum AdminPermission {

	/** W02 dashboard and statistics (read). */
	STATISTICS_READ,

	/** W03 reports (R2: W04 listing review, W11 keyword rules). */
	REPORTS_MANAGE,

	/** W05 user search and User 360. */
	USER_360_VIEW,

	/** W06 sanctions and appeals. */
	SANCTIONS_MANAGE,

	/** W07 disputes: claim, evidence, decide. */
	DISPUTES_DECIDE,

	/** W07 disputes: approve or reject a money action ("Hành động tiền"). */
	DISPUTES_APPROVE_MONEY,

	/** W08 payments, refunds, payouts (R2: W09 reconciliation). */
	FINANCE_OPERATE,

	/** W15 audit log. */
	AUDIT_READ,

	/** W16 admin accounts and roles. */
	STAFF_MANAGE;

	public static final String AUTHORITY_PREFIX = "PERM_";

	public String authority() {
		return AUTHORITY_PREFIX + name();
	}

}

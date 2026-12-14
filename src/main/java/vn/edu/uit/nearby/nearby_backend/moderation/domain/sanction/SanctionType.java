package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

/**
 * {@code sanctions.type} (FR-MD-05). A WARNING changes no account status; a SUSPENSION or
 * PERMANENT_BAN restricts the account (plan R8).
 */
public enum SanctionType {

	WARNING, SUSPENSION, PERMANENT_BAN;

	public boolean restrictsAccount() {
		return this != WARNING;
	}

}

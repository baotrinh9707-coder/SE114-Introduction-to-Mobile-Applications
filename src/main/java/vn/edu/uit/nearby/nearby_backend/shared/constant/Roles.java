package vn.edu.uit.nearby.nearby_backend.shared.constant;

public final class Roles {

	public static final String USER = "USER";

	public static final String ADMIN = "ADMIN";

	/**
	 * A SUSPENDED or BANNED account's 30-minute token, valid only to read its sanction
	 * and appeal it (moderation plan D4).
	 */
	public static final String APPEAL = "APPEAL";

	private Roles() {
	}

}

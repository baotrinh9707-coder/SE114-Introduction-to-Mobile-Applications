package vn.edu.uit.nearby.nearby_backend.identity.application.port;

public enum OneTimeTokenPurpose {

	EMAIL_VERIFICATION, PASSWORD_RESET,

	/** Admin login step: the account must enrol TOTP first (FR-AD-01). */
	ADMIN_TOTP_ENROLLMENT,

	/** Admin login step: the account must choose its own password first (plan D15). */
	ADMIN_PASSWORD_CHANGE

}

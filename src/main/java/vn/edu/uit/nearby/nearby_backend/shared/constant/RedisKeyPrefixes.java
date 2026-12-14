package vn.edu.uit.nearby.nearby_backend.shared.constant;

public final class RedisKeyPrefixes {

	public static final String RATE_LIMIT = "rl:";

	public static final String IDEMPOTENCY = "idem:";

	public static final String EMAIL_VERIFICATION_TOKEN = "ev:";

	public static final String PASSWORD_RESET_TOKEN = "pr:";

	public static final String LOCKED_ACCOUNT = "locked:";

	public static final String LOGIN_FAILURES = "login-failures:";

	public static final String LOGIN_FAILURES_BY_IP = "login-failures-ip:";

	public static final String REGISTRATIONS_BY_IP = "registrations:";

	public static final String ACCOUNT_EMAILS = "account-emails:";

	public static final String OTP_CHALLENGE = "otp:";

	public static final String OTP_RESEND_COOLDOWN = "otp-cooldown:";

	public static final String OTP_DAILY_QUOTA = "otp-daily:";

	public static final String AREA_DAILY_ATTEMPTS = "area-attempts:";

	public static final String LISTING_VIEWS = "listing-views:";

	/**
	 * Per user, the STOMP session ids that are connected now (FR-NT-01 "ngoại tuyến").
	 */
	public static final String CHAT_PRESENCE = "presence:";

	/**
	 * Per user, the message counter of the current minute (FR-CH-03).
	 */
	public static final String CHAT_MESSAGE_RATE = "chat-rate:";

	// Admin Console (FR-AD-01, FR-AD-04)

	/**
	 * One-use step tokens of the admin login: TOTP enrollment and forced password change.
	 */
	public static final String ADMIN_STEP_TOKEN = "admin-step:";

	/**
	 * Per enrollment token, the secret shown but not confirmed yet.
	 */
	public static final String ADMIN_PENDING_TOTP = "admin-totp-pending:";

	/**
	 * Per admin, the last TOTP time step accepted (replay guard).
	 */
	public static final String ADMIN_TOTP_LAST_STEP = "admin-totp-step:";

	/**
	 * Admin-web sessions revoked before their access token expires.
	 */
	public static final String ADMIN_REVOKED_SESSION = "admin-revoked:";

	/**
	 * Per user, set while {@code users.last_active_at} is fresh (at most one write per 5
	 * minutes).
	 */
	public static final String ACTIVITY_THROTTLE = "active:";

	// End of Admin block

	private RedisKeyPrefixes() {
	}

}

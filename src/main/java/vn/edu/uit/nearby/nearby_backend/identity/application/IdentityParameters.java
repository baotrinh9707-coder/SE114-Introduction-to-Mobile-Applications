package vn.edu.uit.nearby.nearby_backend.identity.application;

import java.time.Duration;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.AppParameters;
import vn.edu.uit.nearby.nearby_backend.identity.domain.otp.OtpPolicy;

/**
 * Typed access to the identity module's runtime parameters; values are seeded by Flyway.
 */
@Component
public class IdentityParameters {

	private static final String LOGIN_MAX_FAILED_ATTEMPTS = "auth.login_max_failed_attempts";

	private static final String LOGIN_LOCKOUT_MINUTES = "auth.login_lockout_minutes";

	private static final String REGISTRATIONS_PER_HOUR_PER_IP = "auth.registrations_per_hour_per_ip";

	private static final String ACCOUNT_EMAILS_PER_HOUR = "auth.account_emails_per_hour";

	private static final String EMAIL_VERIFICATION_TTL_HOURS = "auth.email_verification_ttl_hours";

	private static final String PASSWORD_RESET_TTL_MINUTES = "auth.password_reset_ttl_minutes";

	private static final String LOCATION_TERMS_VERSION = "consent.location_terms_version";

	private static final String TERMS_VERSION = "consent.terms_version";

	private static final String PRIVACY_VERSION = "consent.privacy_version";

	private static final String OTP_TTL_SECONDS = "otp.ttl_s";

	private static final String OTP_MAX_ATTEMPTS = "otp.max_attempts";

	private static final String OTP_RESEND_SECONDS = "otp.resend_s";

	private static final String OTP_MAX_PER_DAY = "otp.max_per_day";

	private static final String IMAGE_MAX_BYTES = "image.max_bytes";

	private static final String LOGIN_MAX_FAILED_PER_IP = "auth.login_max_failed_per_ip";

	private static final String ACCOUNT_DELETION_GRACE_DAYS = "account.deletion_grace_days";

	private static final String DISPLAY_NAME_CHANGE_DAYS = "profile.display_name_change_days";

	private static final String AUDIT_RETENTION_MONTHS = "audit.retention_months";

	private final AppParameters parameters;

	public IdentityParameters(AppParameters parameters) {
		this.parameters = parameters;
	}

	public int loginMaxFailedAttempts() {
		return parameters.getInt(LOGIN_MAX_FAILED_ATTEMPTS);
	}

	public int loginMaxFailedAttemptsPerIp() {
		return parameters.getInt(LOGIN_MAX_FAILED_PER_IP);
	}

	public Duration loginLockoutWindow() {
		return Duration.ofMinutes(parameters.getInt(LOGIN_LOCKOUT_MINUTES));
	}

	public int registrationsPerHourPerIp() {
		return parameters.getInt(REGISTRATIONS_PER_HOUR_PER_IP);
	}

	public int accountEmailsPerHour() {
		return parameters.getInt(ACCOUNT_EMAILS_PER_HOUR);
	}

	public Duration emailVerificationTtl() {
		return Duration.ofHours(parameters.getInt(EMAIL_VERIFICATION_TTL_HOURS));
	}

	public Duration passwordResetTtl() {
		return Duration.ofMinutes(parameters.getInt(PASSWORD_RESET_TTL_MINUTES));
	}

	public String locationTermsVersion() {
		return parameters.get(LOCATION_TERMS_VERSION);
	}

	public String termsVersion() {
		return parameters.get(TERMS_VERSION);
	}

	public String privacyVersion() {
		return parameters.get(PRIVACY_VERSION);
	}

	public OtpPolicy otpPolicy() {
		return new OtpPolicy(Duration.ofSeconds(parameters.getInt(OTP_TTL_SECONDS)),
				parameters.getInt(OTP_MAX_ATTEMPTS), Duration.ofSeconds(parameters.getInt(OTP_RESEND_SECONDS)),
				parameters.getInt(OTP_MAX_PER_DAY));
	}

	public long imageMaxBytes() {
		return parameters.getInt(IMAGE_MAX_BYTES);
	}

	public Duration accountDeletionGrace() {
		return Duration.ofDays(parameters.getInt(ACCOUNT_DELETION_GRACE_DAYS));
	}

	public Duration displayNameChangeInterval() {
		return Duration.ofDays(parameters.getInt(DISPLAY_NAME_CHANGE_DAYS));
	}

	/**
	 * How long admin audit rows are kept (FR-AD-03).
	 */
	public int auditRetentionMonths() {
		return parameters.getInt(AUDIT_RETENTION_MONTHS);
	}

}

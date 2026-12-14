package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.identity.application.auth.TokenPair;

/**
 * Commands and outcomes of the Admin Console sign-in (UC-AD-01, W01, plan D16).
 */
public final class AdminSignIn {

	private AdminSignIn() {
	}

	/**
	 * @param identifier the admin's email address (or phone number)
	 * @param totpCode the 6-digit code; may be absent while the account has no
	 * authenticator yet
	 * @param clientIp failed attempts are also counted for it (FR-ID-03)
	 */
	public record LoginCommand(String identifier, String password, @Nullable String totpCode, String clientIp) {

	}

	/**
	 * Where the sign-in stands: signed in, or one more step is needed.
	 */
	public sealed interface Outcome permits SignedIn, EnrollmentRequired, PasswordChangeRequired {

	}

	public record SignedIn(TokenPair tokens) implements Outcome {

	}

	/**
	 * The account has no authenticator yet (FR-AD-01 "buộc đăng ký trước lần dùng đầu").
	 */
	public record EnrollmentRequired(String enrollmentToken, Instant expiresAt) implements Outcome {

	}

	/**
	 * The account was created by someone else and must choose its own password (ch6, plan
	 * D15).
	 */
	public record PasswordChangeRequired(String passwordChangeToken, Instant expiresAt) implements Outcome {

	}

	/**
	 * The secret to add to an authenticator app, as text and as an {@code otpauth://} URI
	 * for a QR code.
	 */
	public record EnrollmentSecret(String secret, String otpauthUri, Instant expiresAt) {

	}

}

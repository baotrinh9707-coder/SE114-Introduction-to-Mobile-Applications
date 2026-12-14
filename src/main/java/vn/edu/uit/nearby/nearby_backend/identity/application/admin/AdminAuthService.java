package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

import vn.edu.uit.nearby.nearby_backend.identity.application.AdminConsoleProperties;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.EnrollmentRequired;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.EnrollmentSecret;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.LoginCommand;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.Outcome;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.PasswordChangeRequired;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.SignedIn;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.AccountAccessPolicy;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.LoginAttempt;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.LoginAttemptGuard;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.AdminSignInState;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.OneTimeTokenPurpose;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.OneTimeTokenStore;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.OneTimeTokenSubject;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountIdentifier;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.PhoneNumber;
import vn.edu.uit.nearby.nearby_backend.identity.domain.RevokeReason;
import vn.edu.uit.nearby.nearby_backend.identity.domain.StoredRefreshToken;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.password.PasswordPolicy;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpSecret;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpSecretCipher;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpVerifier;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.RefreshTokenRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.constant.RedisKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.shared.error.AuthenticationFailedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.ratelimit.RateLimiter;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;

/**
 * Admin Console sign-in (UC-AD-01, FR-AD-01, NFR-30; plan D15, D16, D17, R16): password
 * and TOTP in one call, a forced TOTP enrollment for an account without authenticator, a
 * forced password change for an account someone else created, and admin-web sessions of 8
 * h with a 30-minute idle timeout. A wrong password and a wrong code give the same 401
 * and both count toward the lockout of FR-ID-03.
 */
@Slf4j
@Service
public class AdminAuthService {

	private static final int MAX_WRONG_ENROLLMENT_CODES = 5;

	private static final String STEP_SUBJECT = "ADMIN";

	private final UserRepository users;

	private final UserRoleStore userRoles;

	private final RefreshTokenRepository refreshTokens;

	private final LoginAttemptGuard loginAttempts;

	private final AccountAccessPolicy accessPolicy;

	private final PasswordEncoder passwordEncoder;

	private final PasswordPolicy passwordPolicy;

	private final AdminSessions sessions;

	private final OneTimeTokenStore stepTokens;

	private final AdminSignInState signInState;

	private final TotpKey totpKey;

	private final RateLimiter rateLimiter;

	private final AdminConsoleProperties properties;

	private final Clock clock;

	private final SecureRandom secureRandom = new SecureRandom();

	private final String unknownUserPasswordHash;

	public AdminAuthService(AdminAuthCollaborators collaborators, AdminSessions sessions, TotpKey totpKey,
			AdminConsoleProperties properties, Clock clock) {
		this.users = collaborators.users();
		this.userRoles = collaborators.userRoles();
		this.refreshTokens = collaborators.refreshTokens();
		this.loginAttempts = collaborators.loginAttempts();
		this.accessPolicy = collaborators.accessPolicy();
		this.passwordEncoder = collaborators.passwordEncoder();
		this.passwordPolicy = collaborators.passwordPolicy();
		this.stepTokens = collaborators.stepTokens();
		this.signInState = collaborators.signInState();
		this.rateLimiter = collaborators.rateLimiter();
		this.sessions = sessions;
		this.totpKey = totpKey;
		this.properties = properties;
		this.clock = clock;
		this.unknownUserPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

	/**
	 * UC-AD-01 main flow: identifier, password and TOTP code.
	 * @throws AuthenticationFailedException {@code INVALID_CREDENTIALS} for an unknown
	 * identifier, a non-admin account, a wrong password or a wrong, malformed or replayed
	 * code, without telling which
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.RateLimitExceededException
	 * {@code LOGIN_LOCKED} after too many failures
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException
	 * {@code TOTP_UNAVAILABLE} without {@code ADMIN_TOTP_AES_KEY}
	 */
	@Transactional
	public Outcome login(LoginCommand command) {
		LoginAttempt attempt = new LoginAttempt(AccountIdentifier.parse(command.identifier()), command.clientIp());
		loginAttempts.ensureNotBlocked(attempt);
		TotpSecretCipher cipher = totpKey.requireCipher();
		User admin = authenticate(attempt, command.password());
		accessPolicy.admitLogin(admin);
		Set<AdminRole> roles = requireRoles(admin);
		if (!admin.hasTotp()) {
			loginAttempts.clearFailures(attempt);
			return enrollmentRequired(admin);
		}
		if (!acceptCode(admin, cipher.decrypt(admin.encryptedTotpSecret().orElseThrow()), command.totpCode())) {
			loginAttempts.recordFailure(attempt);
			throw invalidCredentials();
		}
		loginAttempts.clearFailures(attempt);
		return nextStep(admin, roles);
	}

	/**
	 * Creates the secret of the enrollment (shown once; calling again replaces it).
	 * @throws AuthenticationFailedException {@code ADMIN_STEP_TOKEN_INVALID}
	 */
	public EnrollmentSecret startEnrollment(String enrollmentToken) {
		totpKey.requireCipher();
		User admin = users.getRequired(stepSubject(OneTimeTokenPurpose.ADMIN_TOTP_ENROLLMENT, enrollmentToken));
		if (admin.hasTotp()) {
			throw invalidStepToken();
		}
		TotpSecret secret = TotpSecret.generate(secureRandom);
		signInState.savePendingSecret(enrollmentToken, secret.base32(), properties.stepTokenTtl());
		String account = admin.emailAddress().map(EmailAddress::value).orElse(admin.getId().toString());
		return new EnrollmentSecret(secret.base32(), secret.otpauthUri(properties.totpIssuer(), account),
				clock.instant().plus(properties.stepTokenTtl()));
	}

	/**
	 * Stores the seed once the first code from the authenticator matches. Five wrong
	 * codes cancel the enrollment token.
	 * @throws AuthenticationFailedException {@code INVALID_CREDENTIALS} for a wrong code,
	 * {@code ADMIN_STEP_TOKEN_INVALID} for an unknown, used or cancelled token
	 */
	@Transactional
	public Outcome confirmEnrollment(String enrollmentToken, String code) {
		TotpSecretCipher cipher = totpKey.requireCipher();
		User admin = users.getRequired(stepSubject(OneTimeTokenPurpose.ADMIN_TOTP_ENROLLMENT, enrollmentToken));
		TotpSecret secret = signInState.pendingSecret(enrollmentToken)
			.map(TotpSecret::fromBase32)
			.orElseThrow(AdminAuthService::invalidStepToken);
		if (admin.hasTotp()) {
			throw invalidStepToken();
		}
		if (!acceptCode(admin, secret, code)) {
			countWrongEnrollmentCode(enrollmentToken);
			throw invalidCredentials();
		}
		admin.enrolTotp(cipher.encrypt(secret), clock.instant());
		stepTokens.consume(OneTimeTokenPurpose.ADMIN_TOTP_ENROLLMENT, enrollmentToken);
		signInState.deletePendingSecret(enrollmentToken);
		log.info("Admin {} enrolled a TOTP authenticator", admin.getId());
		return nextStep(admin, requireRoles(admin));
	}

	/**
	 * The forced password change of an account created by someone else (plan D15).
	 * @throws InvalidRequestException {@code PASSWORD_REUSED}
	 * @throws vn.edu.uit.nearby.nearby_backend.identity.domain.password.WeakPasswordException
	 */
	@Transactional
	public SignedIn changeRequiredPassword(String passwordChangeToken, String newPassword) {
		User admin = users.getRequired(stepSubject(OneTimeTokenPurpose.ADMIN_PASSWORD_CHANGE, passwordChangeToken));
		if (passwordEncoder.matches(newPassword, admin.getPasswordHash())) {
			throw new InvalidRequestException(ErrorCodes.PASSWORD_REUSED,
					"The new password must differ from the current one.");
		}
		passwordPolicy.validate(newPassword, admin.emailAddress().orElse(null));
		admin.changePassword(passwordEncoder.encode(newPassword), clock.instant());
		stepTokens.consume(OneTimeTokenPurpose.ADMIN_PASSWORD_CHANGE, passwordChangeToken);
		return new SignedIn(sessions.start(admin.getId(), requireRoles(admin)));
	}

	/**
	 * Rotates the refresh token of an admin-web session.
	 * @throws AuthenticationFailedException {@code ADMIN_SESSION_EXPIRED} after 30
	 * minutes without refresh or 8 hours after login; {@code INVALID_REFRESH_TOKEN};
	 * {@code REFRESH_TOKEN_REUSED} (the session is revoked)
	 */
	@Transactional(noRollbackFor = AuthenticationFailedException.class)
	public SignedIn refresh(String refreshToken) {
		StoredRefreshToken stored = adminWebToken(refreshToken).orElseThrow(AdminAuthService::invalidRefreshToken);
		Instant now = clock.instant();
		Instant startedAt = refreshTokens.familyStartedAt(stored.getFamilyId());
		if (stored.isExpiredAt(now) || !sessions.isActive(stored, startedAt)) {
			sessions.end(stored.getFamilyId(), RevokeReason.LOGOUT);
			throw new AuthenticationFailedException(ErrorCodes.ADMIN_SESSION_EXPIRED,
					"The admin session has ended, please sign in again.");
		}
		if (stored.isRevoked() || refreshTokens.revokeIfActive(stored.getId(), now, RevokeReason.ROTATED) == 0) {
			sessions.end(stored.getFamilyId(), RevokeReason.REUSE_DETECTED);
			log.warn("Security event: reuse of a rotated admin refresh token for user {}", stored.getUserId());
			throw new AuthenticationFailedException(ErrorCodes.REFRESH_TOKEN_REUSED,
					"This session is no longer valid, please sign in again.");
		}
		User admin = users.getRequired(stored.getUserId());
		accessPolicy.ensureNotSanctioned(admin);
		Set<AdminRole> roles = userRoles.rolesOf(admin.getId());
		if (!admin.isAdmin() || roles.isEmpty()) {
			sessions.end(stored.getFamilyId(), RevokeReason.ADMIN);
			throw invalidRefreshToken();
		}
		return new SignedIn(sessions.rotate(stored.family(), roles, startedAt));
	}

	/**
	 * Ends the session; unknown or already ended tokens are already logged out.
	 */
	@Transactional
	public void logout(String refreshToken) {
		adminWebToken(refreshToken).ifPresent(stored -> sessions.end(stored.getFamilyId(), RevokeReason.LOGOUT));
	}

	private Optional<StoredRefreshToken> adminWebToken(String refreshToken) {
		return refreshTokens.findByTokenHash(TokenService.sha256Hex(refreshToken))
			.filter(StoredRefreshToken::isAdminWeb);
	}

	private User authenticate(LoginAttempt attempt, String password) {
		Optional<User> admin = findAccount(attempt.identifier()).filter(User::isAdmin);
		String passwordHash = admin.map(User::getPasswordHash).orElse(unknownUserPasswordHash);
		boolean isPasswordCorrect = passwordEncoder.matches(password, passwordHash);
		if (admin.isEmpty() || !isPasswordCorrect) {
			loginAttempts.recordFailure(attempt);
			throw invalidCredentials();
		}
		return admin.get();
	}

	private Optional<User> findAccount(AccountIdentifier identifier) {
		return switch (identifier) {
			case PhoneNumber phone -> users.findByPhoneE164(phone.value());
			case EmailAddress email -> users.findByEmail(email.value()).filter(User::hasVerifiedEmail);
		};
	}

	private Set<AdminRole> requireRoles(User admin) {
		Set<AdminRole> roles = userRoles.rolesOf(admin.getId());
		if (roles.isEmpty()) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED, "This account has no Admin Console role.");
		}
		return roles;
	}

	private boolean acceptCode(User admin, TotpSecret secret, @Nullable String code) {
		Long lastUsedStep = signInState.lastUsedStep(admin.getId()).orElse(null);
		OptionalLong step = TotpVerifier.matchingStep(secret.bytes(), code, clock.instant(), lastUsedStep);
		step.ifPresent(accepted -> signInState.recordUsedStep(admin.getId(), accepted));
		return step.isPresent();
	}

	private Outcome nextStep(User admin, Set<AdminRole> roles) {
		if (admin.isPasswordChangeRequired()) {
			return new PasswordChangeRequired(issueStepToken(OneTimeTokenPurpose.ADMIN_PASSWORD_CHANGE, admin),
					clock.instant().plus(properties.stepTokenTtl()));
		}
		return new SignedIn(sessions.start(admin.getId(), roles));
	}

	private EnrollmentRequired enrollmentRequired(User admin) {
		return new EnrollmentRequired(issueStepToken(OneTimeTokenPurpose.ADMIN_TOTP_ENROLLMENT, admin),
				clock.instant().plus(properties.stepTokenTtl()));
	}

	private String issueStepToken(OneTimeTokenPurpose purpose, User admin) {
		return stepTokens.issue(purpose, new OneTimeTokenSubject(admin.getId(), STEP_SUBJECT),
				properties.stepTokenTtl());
	}

	private UUID stepSubject(OneTimeTokenPurpose purpose, String token) {
		return stepTokens.find(purpose, token)
			.map(OneTimeTokenSubject::userId)
			.orElseThrow(AdminAuthService::invalidStepToken);
	}

	private void countWrongEnrollmentCode(String enrollmentToken) {
		String key = RedisKeyPrefixes.ADMIN_STEP_TOKEN + "wrong:" + TokenService.sha256Hex(enrollmentToken);
		Duration window = properties.stepTokenTtl();
		if (!rateLimiter.tryAcquire(key, MAX_WRONG_ENROLLMENT_CODES - 1, window)) {
			stepTokens.consume(OneTimeTokenPurpose.ADMIN_TOTP_ENROLLMENT, enrollmentToken);
			signInState.deletePendingSecret(enrollmentToken);
		}
	}

	private static AuthenticationFailedException invalidCredentials() {
		return new AuthenticationFailedException(ErrorCodes.INVALID_CREDENTIALS,
				"Email, password or authenticator code is incorrect.");
	}

	private static AuthenticationFailedException invalidStepToken() {
		return new AuthenticationFailedException(ErrorCodes.ADMIN_STEP_TOKEN_INVALID,
				"This sign-in step has expired, please sign in again.");
	}

	private static AuthenticationFailedException invalidRefreshToken() {
		return new AuthenticationFailedException(ErrorCodes.INVALID_REFRESH_TOKEN,
				"The refresh token is invalid or expired, please sign in again.");
	}

}

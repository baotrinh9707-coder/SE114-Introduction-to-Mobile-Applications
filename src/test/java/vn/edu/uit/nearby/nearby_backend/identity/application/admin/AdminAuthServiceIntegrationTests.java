package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.EnrollmentRequired;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.EnrollmentSecret;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.LoginCommand;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.Outcome;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.PasswordChangeRequired;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.SignedIn;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpGenerator;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpSecret;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.constant.RedisKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * UC-AD-01 at the service level (FR-AD-01, plan D15, D16, D17, R16), against PostgreSQL
 * and Redis.
 */
@IntegrationTest
class AdminAuthServiceIntegrationTests {

	private static final String TEMPORARY = "TempPass123";

	@Autowired
	AdminAuthService auth;

	@Autowired
	UserRepository users;

	@Autowired
	UserRoleStore userRoles;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	StringRedisTemplate redis;

	@Test
	@DisplayName("FR-AD-01 acceptance: an account without TOTP must enrol; then change password; then signed in")
	void firstLoginEnrolsThenChangesPassword() {
		User admin = admin(AdminRole.MODERATOR);
		String email = email(admin);

		Outcome first = auth.login(new LoginCommand(email, TEMPORARY, null, ip()));
		assertThat(first).isInstanceOf(EnrollmentRequired.class);
		String enrollmentToken = ((EnrollmentRequired) first).enrollmentToken();
		EnrollmentSecret secret = auth.startEnrollment(enrollmentToken);
		assertThat(secret.otpauthUri()).startsWith("otpauth://totp/").contains(secret.secret());

		Outcome confirmed = auth.confirmEnrollment(enrollmentToken, currentCode(secret.secret()));
		assertThat(confirmed).isInstanceOf(PasswordChangeRequired.class);
		SignedIn signedIn = auth.changeRequiredPassword(((PasswordChangeRequired) confirmed).passwordChangeToken(),
				"NewSecret456");

		assertThat(signedIn.tokens().accessToken()).isNotBlank();
		assertThat(jdbc.sql("SELECT client_type FROM refresh_tokens WHERE user_id = :id")
			.param("id", admin.getId())
			.query(String.class)
			.list()).containsOnly("ADMIN_WEB");
		assertThat(jdbc.sql("SELECT position(:secret IN encode(totp_secret_enc, 'escape')) FROM users WHERE id = :id")
			.param("secret", secret.secret())
			.param("id", admin.getId())
			.query(Integer.class)
			.single()).isZero();
		assertThatThrownBy(() -> auth.confirmEnrollment(enrollmentToken, currentCode(secret.secret())))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("ADMIN_STEP_TOKEN_INVALID");
	}

	@Test
	@DisplayName("plan R16: wrong password and wrong TOTP give the same 401 INVALID_CREDENTIALS; a used code is a replay")
	void wrongFactorsAndReplay() {
		User admin = admin(AdminRole.FINANCE);
		String secret = enrol(admin);
		String email = email(admin);

		assertThatThrownBy(() -> auth.login(new LoginCommand(email, "WrongPass1", currentCode(secret), ip())))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("INVALID_CREDENTIALS");
		assertThatThrownBy(() -> auth.login(new LoginCommand(email, "NewSecret456", "000000", ip())))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("INVALID_CREDENTIALS");
		String code = currentCode(secret);
		assertThat(auth.login(new LoginCommand(email, "NewSecret456", code, ip()))).isInstanceOf(SignedIn.class);
		assertThatThrownBy(() -> auth.login(new LoginCommand(email, "NewSecret456", code, ip())))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("INVALID_CREDENTIALS");
	}

	@Test
	@DisplayName("UC-AD-01: an end-user account cannot sign in to the Admin Console")
	void endUsersCannotSignIn() {
		assertThatThrownBy(() -> auth.login(new LoginCommand("+84900000000", "Secret123", "123456", ip())))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("INVALID_CREDENTIALS");
	}

	@Test
	@DisplayName("FR-AD-01 acceptance: a refresh after 29 min idle works; after 31 min it is refused and the session ends")
	void idleTimeout() {
		User admin = admin(AdminRole.SUPPORT);
		String secret = enrol(admin);
		SignedIn signedIn = (SignedIn) auth
			.login(new LoginCommand(email(admin), "NewSecret456", currentCode(secret), ip()));
		ageNewestToken(admin.getId(), 29);

		SignedIn refreshed = auth.refresh(signedIn.tokens().refreshToken());
		ageNewestToken(admin.getId(), 31);

		assertThatThrownBy(() -> auth.refresh(refreshed.tokens().refreshToken()))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("ADMIN_SESSION_EXPIRED");
		assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE user_id = :id AND revoked_at IS NULL")
			.param("id", admin.getId())
			.query(Integer.class)
			.single()).isZero();
	}

	@Test
	@DisplayName("FR-AD-01: a session older than 8 h is refused even when busy; a rotated token reused ends the session")
	void absoluteLimitAndReuse() {
		User admin = admin(AdminRole.SUPPORT);
		String secret = enrol(admin);
		SignedIn signedIn = (SignedIn) auth
			.login(new LoginCommand(email(admin), "NewSecret456", currentCode(secret), ip()));
		SignedIn rotated = auth.refresh(signedIn.tokens().refreshToken());

		assertThatThrownBy(() -> auth.refresh(signedIn.tokens().refreshToken()))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("REFRESH_TOKEN_REUSED");

		forgetUsedStep(admin.getId());
		SignedIn other = (SignedIn) auth
			.login(new LoginCommand(email(admin), "NewSecret456", currentCode(secret), ip()));
		SignedIn busy = auth.refresh(other.tokens().refreshToken());
		jdbc.sql("""
				UPDATE refresh_tokens SET created_at = now() - interval '8 hours 1 minute'
				WHERE token_hash = :hash""")
			.param("hash", TokenService.sha256Hex(other.tokens().refreshToken()))
			.update();

		assertThatThrownBy(() -> auth.refresh(busy.tokens().refreshToken()))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("ADMIN_SESSION_EXPIRED");
		assertThat(rotated.tokens().refreshTokenExpiresAt()).isBefore(Instant.now().plusSeconds(8 * 3600 + 5));
	}

	@Test
	@DisplayName("D16: an Android refresh token is not accepted by the admin refresh; logout ends the admin session")
	void logoutAndUnknownTokens() {
		User admin = admin(AdminRole.SUPPORT);
		String secret = enrol(admin);
		SignedIn signedIn = (SignedIn) auth
			.login(new LoginCommand(email(admin), "NewSecret456", currentCode(secret), ip()));

		auth.logout(signedIn.tokens().refreshToken());
		auth.logout("unknown-token");

		assertThatThrownBy(() -> auth.refresh("unknown-token")).extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("INVALID_REFRESH_TOKEN");
		assertThatThrownBy(() -> auth.refresh(signedIn.tokens().refreshToken()))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isIn("REFRESH_TOKEN_REUSED", "ADMIN_SESSION_EXPIRED");
	}

	@Test
	@DisplayName("five wrong enrollment codes cancel the enrollment token")
	void wrongEnrollmentCodes() {
		User admin = admin(AdminRole.MODERATOR);
		String token = ((EnrollmentRequired) auth.login(new LoginCommand(email(admin), TEMPORARY, null, ip())))
			.enrollmentToken();
		auth.startEnrollment(token);

		for (int i = 0; i < 5; i++) {
			assertThatThrownBy(() -> auth.confirmEnrollment(token, "000000"))
				.extracting(AdminAuthServiceIntegrationTests::code)
				.isEqualTo("INVALID_CREDENTIALS");
		}
		assertThatThrownBy(() -> auth.confirmEnrollment(token, "000000"))
			.extracting(AdminAuthServiceIntegrationTests::code)
			.isEqualTo("ADMIN_STEP_TOKEN_INVALID");
	}

	/**
	 * Enrols TOTP and sets the password NewSecret456; returns the base32 secret.
	 */
	private String enrol(User admin) {
		String token = ((EnrollmentRequired) auth.login(new LoginCommand(email(admin), TEMPORARY, null, ip())))
			.enrollmentToken();
		String secret = auth.startEnrollment(token).secret();
		Outcome confirmed = auth.confirmEnrollment(token, currentCode(secret));
		auth.changeRequiredPassword(((PasswordChangeRequired) confirmed).passwordChangeToken(), "NewSecret456");
		jdbc.sql("UPDATE refresh_tokens SET revoked_at = now(), revoke_reason = 'LOGOUT' WHERE user_id = :id")
			.param("id", admin.getId())
			.update();
		forgetUsedStep(admin.getId());
		return secret;
	}

	private void forgetUsedStep(UUID adminId) {
		redis.delete(RedisKeyPrefixes.ADMIN_TOTP_LAST_STEP + adminId);
	}

	private void ageNewestToken(UUID adminId, int minutes) {
		jdbc.sql("""
				UPDATE refresh_tokens SET created_at = now() - make_interval(mins => :minutes)
				WHERE id = (SELECT id FROM refresh_tokens WHERE user_id = :id AND revoked_at IS NULL
				            ORDER BY created_at DESC LIMIT 1)""")
			.param("minutes", minutes)
			.param("id", adminId)
			.update();
	}

	private static String currentCode(String base32Secret) {
		return TotpGenerator.codeAt(TotpSecret.fromBase32(base32Secret).bytes(), TotpGenerator.stepAt(Instant.now()));
	}

	private User admin(AdminRole... roles) {
		User admin = users
			.saveAndFlush(User.administrator(EmailAddress.of("signin-" + UUID.randomUUID() + "@example.com"),
					passwordEncoder.encode(TEMPORARY), "Sign-in Test", Instant.now()));
		transactionTemplate.executeWithoutResult(
				status -> userRoles.replace(admin.getId(), Set.of(roles), admin.getId(), Instant.now()));
		return admin;
	}

	private static String email(User admin) {
		return admin.emailAddress().orElseThrow().value();
	}

	private static String ip() {
		return "10.9." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
	}

	private static String code(Throwable ex) {
		return ((BusinessException) ex).getCode();
	}

}

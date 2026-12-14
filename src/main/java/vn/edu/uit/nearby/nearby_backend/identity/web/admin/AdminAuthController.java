package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminAuthService;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.EnrollmentRequired;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.LoginCommand;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.Outcome;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.PasswordChangeRequired;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.SignedIn;
import vn.edu.uit.nearby.nearby_backend.identity.web.dto.RefreshTokenRequest;
import vn.edu.uit.nearby.nearby_backend.identity.web.dto.TokenResponse;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;

/**
 * W01 Admin Console sign-in (UC-AD-01, FR-AD-01, NFR-30; plan D15, D16). A step that is
 * still needed answers 403 with the token of that step in the problem body.
 */
@Tag(name = "Admin: sign-in",
		description = "Password + TOTP, TOTP enrollment, forced password change, "
				+ "admin-web sessions of 8 h with 30 min idle timeout (FR-AD-01; W01)")
@SecurityRequirements
@RestController
@RequestMapping(ApiPaths.ADMIN_AUTH_BASE)
public class AdminAuthController {

	private static final String STEPS = "TOTP_ENROLLMENT_REQUIRED (enrollmentToken, expiresAt) | "
			+ "PASSWORD_CHANGE_REQUIRED (passwordChangeToken, expiresAt)";

	private final AdminAuthService auth;

	public AdminAuthController(AdminAuthService auth) {
		this.auth = auth;
	}

	@Operation(operationId = "adminLogin", summary = "Sign in with email, password and TOTP code (UC-AD-01)")
	@PostMapping("/login")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED | INVALID_EMAIL | INVALID_PHONE")
	@ApiResponse(responseCode = "401",
			description = "INVALID_CREDENTIALS: unknown account, not an admin, wrong password or wrong/used code "
					+ "(identical answers)")
	@ApiResponse(responseCode = "403",
			description = STEPS + " | ACCOUNT_BANNED: disabled | ACCESS_DENIED: no Admin Console role")
	@ApiResponse(responseCode = "429", description = "LOGIN_LOCKED: 5 failures in 15 min; see Retry-After")
	@ApiResponse(responseCode = "503", description = "TOTP_UNAVAILABLE: ADMIN_TOTP_AES_KEY is not set")
	public TokenResponse login(@Valid @RequestBody AdminLoginRequest request, HttpServletRequest http) {
		return signedIn(auth.login(
				new LoginCommand(request.identifier(), request.password(), request.totpCode(), http.getRemoteAddr())));
	}

	@Operation(operationId = "adminStartTotpEnrollment",
			summary = "Create the TOTP secret of the enrollment; calling again replaces it")
	@PostMapping("/totp/enrollment")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401", description = "ADMIN_STEP_TOKEN_INVALID: unknown, used or expired token")
	@ApiResponse(responseCode = "503", description = "TOTP_UNAVAILABLE")
	public TotpEnrollmentResponse startEnrollment(@Valid @RequestBody TotpEnrollmentRequest request) {
		return TotpEnrollmentResponse.from(auth.startEnrollment(request.enrollmentToken()));
	}

	@Operation(operationId = "adminConfirmTotpEnrollment",
			summary = "Confirm the authenticator with its first code; then sign in or change the password")
	@PostMapping("/totp/enrollment/confirm")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401",
			description = "INVALID_CREDENTIALS: wrong code (5 cancel the enrollment) | ADMIN_STEP_TOKEN_INVALID")
	@ApiResponse(responseCode = "403", description = "PASSWORD_CHANGE_REQUIRED (passwordChangeToken, expiresAt)")
	@ApiResponse(responseCode = "503", description = "TOTP_UNAVAILABLE")
	public TokenResponse confirmEnrollment(@Valid @RequestBody TotpConfirmRequest request) {
		return signedIn(auth.confirmEnrollment(request.enrollmentToken(), request.code()));
	}

	@Operation(operationId = "adminChangeRequiredPassword",
			summary = "Choose an own password after the first sign-in (plan D15)")
	@PostMapping("/password")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "WEAK_PASSWORD (violations) | PASSWORD_REUSED")
	@ApiResponse(responseCode = "401", description = "ADMIN_STEP_TOKEN_INVALID")
	public TokenResponse changeRequiredPassword(@Valid @RequestBody RequiredPasswordChangeRequest request) {
		return TokenResponse
			.from(auth.changeRequiredPassword(request.passwordChangeToken(), request.newPassword()).tokens());
	}

	@Operation(operationId = "adminRefresh",
			summary = "Rotate the refresh token of an admin-web session; call it on user activity only")
	@PostMapping("/refresh")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401",
			description = "ADMIN_SESSION_EXPIRED: 30 min without refresh or 8 h after sign-in | INVALID_REFRESH_TOKEN "
					+ "| REFRESH_TOKEN_REUSED (the session is revoked)")
	@ApiResponse(responseCode = "403", description = "ACCOUNT_BANNED: the account was disabled")
	public TokenResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
		return TokenResponse.from(auth.refresh(request.refreshToken()).tokens());
	}

	@Operation(operationId = "adminLogout", summary = "End the admin-web session; its access token stops at once")
	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(@Valid @RequestBody RefreshTokenRequest request) {
		auth.logout(request.refreshToken());
	}

	private static TokenResponse signedIn(Outcome outcome) {
		return switch (outcome) {
			case SignedIn signedIn -> TokenResponse.from(signedIn.tokens());
			case EnrollmentRequired step -> throw new OperationNotAllowedException(ErrorCodes.TOTP_ENROLLMENT_REQUIRED,
					"Add an authenticator app before the first sign-in.",
					Map.of("enrollmentToken", step.enrollmentToken(), "expiresAt", step.expiresAt()));
			case PasswordChangeRequired step -> throw new OperationNotAllowedException(
					ErrorCodes.PASSWORD_CHANGE_REQUIRED, "Choose your own password before the first sign-in.",
					Map.of("passwordChangeToken", step.passwordChangeToken(), "expiresAt", step.expiresAt()));
		};
	}

}

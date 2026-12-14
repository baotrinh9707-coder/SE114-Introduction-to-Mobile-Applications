package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * W01 sign-in (FR-AD-01 "Định danh, mật khẩu, mã TOTP").
 */
public record AdminLoginRequest(
		@Schema(description = "Email of the admin account",
				example = "admin@example.com") @NotBlank @Size(max = 254) String identifier,
		@Schema(example = "Secret123") @NotBlank @Size(max = 200) String password,
		@Schema(description = "6-digit code of the authenticator app; leave out while the account has none yet",
				example = "287082") @Pattern(regexp = "\\d{6}") @Nullable String totpCode) {

}

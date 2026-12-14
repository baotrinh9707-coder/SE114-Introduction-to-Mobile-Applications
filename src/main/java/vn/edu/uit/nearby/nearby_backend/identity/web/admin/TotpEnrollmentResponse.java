package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminSignIn.EnrollmentSecret;

public record TotpEnrollmentResponse(
		@Schema(description = "Base32 secret to type into an authenticator app; shown once",
				example = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP") String secret,
		@Schema(description = "Key URI to show as a QR code",
				example = "otpauth://totp/Nearby%20Admin:admin%40example.com?secret=JBSW...&issuer=Nearby%20Admin&algorithm=SHA1&digits=6&period=30") String otpauthUri,
		@Schema(description = "Confirm before this time, else sign in again") Instant expiresAt) {

	static TotpEnrollmentResponse from(EnrollmentSecret secret) {
		return new TotpEnrollmentResponse(secret.secret(), secret.otpauthUri(), secret.expiresAt());
	}

}

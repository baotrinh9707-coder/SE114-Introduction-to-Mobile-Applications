package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TotpEnrollmentRequest(@Schema(description = "enrollmentToken of the 403 TOTP_ENROLLMENT_REQUIRED answer",
		example = "kq3V...") @NotBlank @Size(max = 100) String enrollmentToken) {

}

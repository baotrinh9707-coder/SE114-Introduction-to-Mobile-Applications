package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TotpConfirmRequest(@Schema(example = "kq3V...") @NotBlank @Size(max = 100) String enrollmentToken,
		@Schema(description = "First 6-digit code shown by the authenticator app",
				example = "287082") @NotBlank @Pattern(regexp = "\\d{6}") String code) {

}

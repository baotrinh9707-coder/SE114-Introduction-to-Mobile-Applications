package vn.edu.uit.nearby.nearby_backend.identity.web.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RequiredPasswordChangeRequest(
		@Schema(description = "passwordChangeToken of the 403 PASSWORD_CHANGE_REQUIRED answer",
				example = "Zx81...") @NotBlank @Size(max = 100) String passwordChangeToken,
		@Schema(description = "At least 8 characters with letters and digits, not the temporary one",
				example = "NewSecret456") @NotBlank @Size(max = 200) String newPassword) {

}

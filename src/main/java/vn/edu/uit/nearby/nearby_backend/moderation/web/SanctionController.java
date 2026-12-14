package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import vn.edu.uit.nearby.nearby_backend.moderation.application.AppealService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.AppealService.AppealView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService.SanctionView;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.AppealForm;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;

/**
 * A36 sanction notice and appeal (FR-MD-06, UC-SP-04). A SUSPENDED or BANNED account
 * reaches it with the appeal token of its sign-in refusal (plan D4), which opens only the
 * sanction it names.
 */
@Tag(name = "Sanctions", description = "My sanctions and the appeal (FR-MD-05, FR-MD-06, UC-SP-04; A36)")
@RestController
public class SanctionController {

	private final SanctionService sanctions;

	private final AppealService appeals;

	public SanctionController(SanctionService sanctions, AppealService appeals) {
		this.sanctions = sanctions;
		this.appeals = appeals;
	}

	@Operation(operationId = "listMySanctions",
			summary = "My sanctions, newest first, with the appeal deadline and status (warnings included)")
	@GetMapping(ApiPaths.MY_SANCTIONS)
	public List<SanctionView> mine() {
		return sanctions.mine(CurrentUser.requireId());
	}

	@Operation(operationId = "getSanction",
			summary = "A36: one sanction; works with a normal token or the appeal token of the sign-in refusal")
	@GetMapping(ApiPaths.SANCTION_DETAIL)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404",
			description = "SANCTION_NOT_FOUND: unknown, someone else's, or not the one the appeal token names")
	public SanctionView get(@PathVariable UUID sanctionId) {
		requireAppealScope(sanctionId);
		return sanctions.ofUser(CurrentUser.requireId(), sanctionId);
	}

	@Operation(operationId = "appealSanction",
			summary = "Appeal once within appeal.window_days = 14 of the start (UC-SP-04, FR-MD-06)")
	@PostMapping(ApiPaths.SANCTION_APPEAL)
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: statement blank or over 1000")
	@ApiResponse(responseCode = "404", description = "SANCTION_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "APPEAL_EXISTS: one appeal per sanction "
			+ "| APPEAL_WINDOW_CLOSED | SANCTION_STATUS_CONFLICT: lifted or expired (R23)")
	public AppealView appeal(@PathVariable UUID sanctionId, @Valid @RequestBody AppealForm request) {
		requireAppealScope(sanctionId);
		return appeals.submit(CurrentUser.requireId(), sanctionId, request.statement());
	}

	private static void requireAppealScope(UUID sanctionId) {
		CurrentUser.appealSanctionId().filter(allowed -> !allowed.equals(sanctionId)).ifPresent(other -> {
			throw new ResourceNotFoundException(ErrorCodes.SANCTION_NOT_FOUND, "Sanction not found.");
		});
	}

}

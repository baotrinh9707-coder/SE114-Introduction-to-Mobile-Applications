package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.PartyDisputeView;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.AddEvidence;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.OpenDisputeForm;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * A35 "Báo cáo vấn đề" of a trade, a review or a no-show (FR-MD-03, UC-SP-02, UC-SP-03).
 * Someone else's dispute is 404 (FR-ID-18).
 */
@Tag(name = "Disputes", description = "Open, follow and withdraw a dispute (FR-MD-03, UC-SP-02/03; A35, A22)")
@RestController
public class DisputeController {

	private final DisputeService disputes;

	public DisputeController(DisputeService disputes) {
		this.disputes = disputes;
	}

	@Operation(operationId = "openDispute",
			summary = "Open a dispute; an ACCEPTED trade is put on hold and reputation changes are frozen "
					+ "(UC-SP-02 steps 1-6, UC-SP-03)")
	@PostMapping(ApiPaths.DISPUTES_BASE)
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: the id the type needs is missing")
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: account not ACTIVE")
	@ApiResponse(responseCode = "404",
			description = "TRANSACTION_NOT_FOUND | REVIEW_NOT_FOUND | "
					+ "APPOINTMENT_NOT_FOUND: unknown or the caller is not the party who may dispute it")
	@ApiResponse(responseCode = "409",
			description = "DISPUTE_OPEN: one is already open on it (R11) "
					+ "| DISPUTE_WINDOW_CLOSED: dispute.window_days = 7 passed (D6) | TX_STATE_CONFLICT")
	@ApiResponse(responseCode = "422", description = "IMAGE_INVALID: a photo is not the caller's READY photo")
	public PartyDisputeView open(@Valid @RequestBody OpenDisputeForm request) {
		return disputes.open(request.toOpenDispute(CurrentUser.requireId()));
	}

	@Operation(operationId = "listMyDisputes", summary = "Disputes I raised or that are against me, newest first")
	@GetMapping(ApiPaths.DISPUTES_BASE)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<PartyDisputeView> mine(@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return disputes.mine(CurrentUser.requireId(), cursor, limit);
	}

	@Operation(operationId = "getDispute", summary = "One dispute with the evidence I sent (plan D9)")
	@GetMapping(ApiPaths.DISPUTE_DETAIL)
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND: unknown or not a party")
	public PartyDisputeView get(@PathVariable UUID disputeId) {
		return disputes.ofParty(CurrentUser.requireId(), disputeId);
	}

	@Operation(operationId = "addDisputeEvidence",
			summary = "Add a text and/or up to 3 photos while the dispute is OPEN or IN_REVIEW (FR-MD-03)")
	@PostMapping(ApiPaths.DISPUTE_DETAIL + "/evidence")
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: neither text nor photos")
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND: unknown or not a party")
	@ApiResponse(responseCode = "409", description = "DISPUTE_STATUS_CONFLICT: already resolved or withdrawn")
	@ApiResponse(responseCode = "422", description = "IMAGE_INVALID")
	public PartyDisputeView addEvidence(@PathVariable UUID disputeId, @Valid @RequestBody AddEvidence request) {
		return disputes.addEvidence(CurrentUser.requireId(), disputeId, request.text(), request.images());
	}

	@Operation(operationId = "withdrawDispute",
			summary = "The one who raised it withdraws it while OPEN; the trade resumes, reputation unfreezes "
					+ "(tab:sm-moderation OPEN → WITHDRAWN)")
	@PostMapping(ApiPaths.DISPUTE_DETAIL + "/withdraw")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND: unknown or not the one who raised it")
	@ApiResponse(responseCode = "409", description = "DISPUTE_STATUS_CONFLICT: not OPEN any more")
	public PartyDisputeView withdraw(@PathVariable UUID disputeId) {
		return disputes.withdraw(CurrentUser.requireId(), disputeId);
	}

}

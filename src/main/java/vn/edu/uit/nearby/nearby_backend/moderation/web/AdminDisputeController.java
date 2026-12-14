package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import vn.edu.uit.nearby.nearby_backend.moderation.TradeTranscripts.TranscriptLine;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.AdminDisputeView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.Decision;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.QueueFilter;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.AddEvidence;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.DisputeResolution;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.RejectProposal;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.VersionOnly;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * W07 disputes (FR-MD-04, FR-MD-07, UC-AD-06). A decision with REFUND or RELEASE is a
 * proposal that Finance approves or rejects (two-person rule, plan D7).
 */
@Tag(name = "Admin: disputes",
		description = "Dispute queue, evidence, resolution and Finance approval (FR-MD-04/07, UC-AD-06; W07)")
@RestController
@RequestMapping(ApiPaths.ADMIN_DISPUTES)
public class AdminDisputeController {

	private final DisputeService disputes;

	public AdminDisputeController(DisputeService disputes) {
		this.disputes = disputes;
	}

	@Operation(operationId = "adminListDisputes",
			summary = "W07 queue: PAYMENT disputes with held money first, then oldest; awaitingApproval=true is the "
					+ "Finance queue")
	@PreAuthorize(AdminPermissions.DISPUTES_READ)
	@GetMapping
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<AdminDisputeView> list(@RequestParam(required = false) @Nullable DisputeStatus status,
			@RequestParam(required = false) @Nullable DisputeType type,
			@RequestParam(required = false) @Nullable Boolean awaitingApproval,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return disputes.page(new QueueFilter(status, type, awaitingApproval), cursor, limit);
	}

	@Operation(operationId = "adminGetDispute",
			summary = "W07 detail: both parties' evidence, the trade, the payment and any waiting proposal")
	@PreAuthorize(AdminPermissions.DISPUTES_READ)
	@GetMapping("/{disputeId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND")
	public AdminDisputeView get(@PathVariable UUID disputeId) {
		return disputes.detail(disputeId);
	}

	@Operation(operationId = "adminGetDisputeTranscript",
			summary = "The chat of the trade (UC-AD-06 step 2); each read writes an audit row (FR-AD-03)")
	@PreAuthorize(AdminPermissions.DISPUTES_DECIDE)
	@GetMapping("/{disputeId}/transcript")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND")
	public List<TranscriptLine> transcript(@PathVariable UUID disputeId) {
		return disputes.transcript(CurrentUser.requireId(), disputeId);
	}

	@Operation(operationId = "adminClaimDispute", summary = "Take an OPEN dispute: IN_REVIEW, assigned to me")
	@PreAuthorize(AdminPermissions.DISPUTES_DECIDE)
	@PostMapping("/{disputeId}/claim")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "SAME_OPERATOR_FORBIDDEN: the moderator is a party (E2)")
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "DISPUTE_STATUS_CONFLICT | VERSION_CONFLICT")
	public AdminDisputeView claim(@PathVariable UUID disputeId, @Valid @RequestBody VersionOnly request) {
		return disputes.claim(CurrentUser.requireId(), disputeId, request.version());
	}

	@Operation(operationId = "adminAddDisputeEvidence", summary = "Attach a note or photos of my own (step 3)")
	@PreAuthorize(AdminPermissions.DISPUTES_DECIDE)
	@PostMapping("/{disputeId}/evidence")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "DISPUTE_STATUS_CONFLICT")
	@ApiResponse(responseCode = "422", description = "IMAGE_INVALID")
	public AdminDisputeView addEvidence(@PathVariable UUID disputeId, @Valid @RequestBody AddEvidence request) {
		return disputes.addStaffEvidence(CurrentUser.requireId(), disputeId, request.text(), request.images());
	}

	@Operation(operationId = "adminResolveDispute",
			summary = "UPHELD or REJECTED with actions; REFUND/RELEASE wait for Finance, the rest apply now "
					+ "(UC-AD-06 steps 4-8)")
	@PreAuthorize(AdminPermissions.DISPUTES_DECIDE)
	@PostMapping("/{disputeId}/resolution")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "REASON_REQUIRED: note blank")
	@ApiResponse(responseCode = "403", description = "SAME_OPERATOR_FORBIDDEN: not the assigned moderator")
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "DISPUTE_STATUS_CONFLICT: not IN_REVIEW or a proposal waits "
					+ "| PAYMENT_ALREADY_RELEASED: REFUND after release (E3) | VERSION_CONFLICT")
	@ApiResponse(responseCode = "422",
			description = "INVALID_DISPUTE_ACTION: REFUND with RELEASE, or an action that does not fit the type (R19)")
	public AdminDisputeView resolve(@PathVariable UUID disputeId, @Valid @RequestBody DisputeResolution request) {
		return disputes.decide(disputeId, new Decision(CurrentUser.requireId(), request.version(), request.outcome(),
				Set.copyOf(request.chosenActions()), request.note()));
	}

	@Operation(operationId = "adminApproveDisputeProposal",
			summary = "Finance approves the money action; it runs now and the dispute is resolved (D7)")
	@PreAuthorize(AdminPermissions.DISPUTES_APPROVE_MONEY)
	@PostMapping("/{disputeId}/approve")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403",
			description = "SAME_OPERATOR_FORBIDDEN: the proposer or a party cannot approve (two-person rule)")
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "DISPUTE_STATUS_CONFLICT: no proposal waits "
			+ "| PAYMENT_ALREADY_RELEASED (E3) | VERSION_CONFLICT")
	public AdminDisputeView approve(@PathVariable UUID disputeId, @Valid @RequestBody VersionOnly request) {
		return disputes.approve(CurrentUser.requireId(), disputeId, request.version());
	}

	@Operation(operationId = "adminRejectDisputeProposal",
			summary = "Finance sends the proposal back; the dispute stays IN_REVIEW without it (UC-AD-06 A4)")
	@PreAuthorize(AdminPermissions.DISPUTES_APPROVE_MONEY)
	@PostMapping("/{disputeId}/reject-proposal")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "REASON_REQUIRED")
	@ApiResponse(responseCode = "403", description = "SAME_OPERATOR_FORBIDDEN")
	@ApiResponse(responseCode = "404", description = "DISPUTE_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "DISPUTE_STATUS_CONFLICT | VERSION_CONFLICT")
	public AdminDisputeView rejectProposal(@PathVariable UUID disputeId, @Valid @RequestBody RejectProposal request) {
		return disputes.rejectProposal(CurrentUser.requireId(), disputeId, request.version(), request.reason());
	}

}

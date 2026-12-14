package vn.edu.uit.nearby.nearby_backend.payment.web;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.payment.FinanceOperations.FinancePayment;
import vn.edu.uit.nearby.nearby_backend.payment.FinanceOperations.FinanceRefund;
import vn.edu.uit.nearby.nearby_backend.payment.FinanceOperations.PayoutBatch;
import vn.edu.uit.nearby.nearby_backend.payment.FinanceOperations.PayoutBatchSummary;
import vn.edu.uit.nearby.nearby_backend.payment.application.FinanceService;
import vn.edu.uit.nearby.nearby_backend.payment.web.PaymentRequests.MarkPayoutFailedRequest;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminPermissions;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.idempotency.Idempotent;

/**
 * Finance operations of W08 (FR-AD-09, FR-PM-07, FR-PM-08; plan PD-10) for the FINANCE
 * permission of an admin-web session (FINANCE or SUPER_ADMIN, {@code tab:perm-admin},
 * register PM-W2). Account numbers are masked everywhere, the CSV included.
 */
@Tag(name = "Admin finance", description = "Payments, failed refunds, manual payout batches (FR-AD-09; W08)")
@RestController
@RequestMapping(ApiPaths.ADMIN_BASE)
@PreAuthorize(AdminPermissions.FINANCE_OPERATE)
public class FinanceController {

	private static final String KEY = "UUID; resending the same key and body returns the stored response";

	private final FinanceService finance;

	public FinanceController(FinanceService finance) {
		this.finance = finance;
	}

	@Operation(operationId = "adminListPayments", summary = "All payments, newest first, optionally by status (W08)")
	@GetMapping("/payments")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: unknown status")
	public CursorPage<FinancePayment> payments(@RequestParam(required = false) @Nullable String status,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return finance.payments(status, cursor, limit);
	}

	@Operation(operationId = "adminListRefunds",
			summary = "Refunds, newest first; status=REFUND_FAILED is the Finance task list (FR-PM-08)")
	@GetMapping("/refunds")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: unknown status")
	public CursorPage<FinanceRefund> refunds(@RequestParam(required = false) @Nullable String status,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return finance.refunds(status, cursor, limit);
	}

	@Operation(operationId = "adminRetryRefund",
			summary = "Start a REFUND_FAILED refund again with a full set of attempts")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true, description = KEY)
	@PostMapping("/refunds/{refundId}/retry")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "REFUND_NOT_FOUND")
	@ApiResponse(responseCode = "409", description = "PAYMENT_STATUS_CONFLICT: the refund is not REFUND_FAILED")
	public FinanceRefund retryRefund(@PathVariable UUID refundId,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		return finance.retryRefund(refundId, CurrentUser.requireId());
	}

	@Operation(operationId = "adminCreatePayoutBatch",
			summary = "Put every due PENDING payout whose seller account is past its 24 h lock into a manual batch")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true, description = KEY)
	@PostMapping("/payouts/batches")
	@ApiResponse(responseCode = "201", description = "The batch (it may be empty); Location points to it")
	public ResponseEntity<PayoutBatch> createBatch(@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		PayoutBatch batch = finance.createPayoutBatch(CurrentUser.requireId());
		return ResponseEntity.created(URI.create(ApiPaths.ADMIN_PAYOUT_BATCHES + "/" + batch.batchRef())).body(batch);
	}

	@Operation(operationId = "adminListPayoutBatches",
			summary = "Payout batches, newest first, with counts by status (W08, BG-3)")
	@GetMapping("/payouts/batches")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "INVALID_CURSOR")
	public CursorPage<PayoutBatchSummary> batches(@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return finance.payoutBatches(cursor, limit);
	}

	@Operation(operationId = "adminGetPayoutBatch", summary = "One payout batch with its masked lines")
	@GetMapping("/payouts/batches/{batchRef}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "PAYOUT_BATCH_NOT_FOUND")
	public PayoutBatch batch(@PathVariable String batchRef) {
		return finance.payoutBatch(batchRef);
	}

	@Operation(operationId = "adminExportPayoutBatch", summary = "The batch as CSV, account numbers masked")
	@GetMapping(value = "/payouts/batches/{batchRef}/csv", produces = "text/csv")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "PAYOUT_BATCH_NOT_FOUND")
	public ResponseEntity<String> batchCsv(@PathVariable String batchRef) {
		return ResponseEntity.ok()
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + batchRef + ".csv\"")
			.contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
			.body(finance.payoutBatchCsv(batchRef));
	}

	@Operation(operationId = "adminMarkPayoutBatchPaid",
			summary = "The bank paid the batch: every PROCESSING payout becomes PAID (PayoutPaid)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true, description = KEY)
	@PostMapping("/payouts/batches/{batchRef}/mark-paid")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "PAYOUT_BATCH_NOT_FOUND")
	public PayoutBatch markPaid(@PathVariable String batchRef,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		return finance.markPayoutBatchPaid(batchRef, CurrentUser.requireId());
	}

	@Operation(operationId = "adminMarkPayoutFailed",
			summary = "The bank refused one payout: FAILED; it is retried once the seller saves an account")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true, description = KEY)
	@PostMapping("/payouts/{payoutId}/mark-failed")
	@ApiResponse(responseCode = "204", description = "Marked failed")
	@ApiResponse(responseCode = "404", description = "PAYOUT_BATCH_NOT_FOUND: unknown payout")
	@ApiResponse(responseCode = "409", description = "PAYMENT_STATUS_CONFLICT: the payout is not PROCESSING")
	public ResponseEntity<Void> markFailed(@PathVariable UUID payoutId,
			@Valid @RequestBody MarkPayoutFailedRequest request,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		finance.markPayoutFailed(payoutId, request.reason(), CurrentUser.requireId());
		return ResponseEntity.noContent().build();
	}

}

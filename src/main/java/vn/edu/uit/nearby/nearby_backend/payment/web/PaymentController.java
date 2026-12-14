package vn.edu.uit.nearby.nearby_backend.payment.web;

import java.net.URI;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentMethodService;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentMethodService.PaymentOptions;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentQueries;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentQueries.PaymentDetail;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentQueries.PaymentHistoryItem;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentQueries.PaymentRole;
import vn.edu.uit.nearby.nearby_backend.payment.application.SafePaymentService;
import vn.edu.uit.nearby.nearby_backend.payment.application.VietQrService;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.web.PaymentRequests.ChoosePaymentMethodRequest;
import vn.edu.uit.nearby.nearby_backend.payment.web.PaymentRequests.SafePaymentStartedResponse;
import vn.edu.uit.nearby.nearby_backend.payment.web.PaymentRequests.VietQrIssuedResponse;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.constant.HeaderNames;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.idempotency.Idempotent;

/**
 * Paying a transaction and the payment history (FR-PM-01, 03, 04, 10, 12; UC-PM-01, 03,
 * 04, 05, 06; screens A22, A23, A25). Someone else's transaction or payment is 404.
 */
@Tag(name = "Payments", description = "Payment method, VietQR, Safe Payment, history and receipts (FR-PM; A22-A25)")
@RestController
@RequestMapping(ApiPaths.API_V1)
public class PaymentController {

	static final String IDEMPOTENCY_KEY_DESCRIPTION = "UUID; resending the same key and body returns the stored "
			+ "response";

	private final PaymentMethodService methods;

	private final VietQrService vietQr;

	private final SafePaymentService safePayments;

	private final PaymentQueries queries;

	public PaymentController(PaymentMethodService methods, VietQrService vietQr, SafePaymentService safePayments,
			PaymentQueries queries) {
		this.methods = methods;
		this.vietQr = vietQr;
		this.safePayments = safePayments;
		this.queries = queries;
	}

	@Operation(operationId = "getPaymentOptions",
			summary = "The methods the buyer may choose, with fee, total or the reason a method is off (UC-PM-01, A22/A23)")
	@GetMapping("/transactions/{transactionId}/payment-options")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND: unknown or not the caller's")
	public PaymentOptions options(@PathVariable UUID transactionId) {
		return methods.options(CurrentUser.requireId(), transactionId);
	}

	@Operation(operationId = "choosePaymentMethod",
			summary = "Choose CASH, BANK_TRANSFER_QR or SAFE_PAYMENT; voids an issued QR (UC-PM-01, FR-PM-01)")
	@PutMapping("/transactions/{transactionId}/payment-method")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the buyer")
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "TRANSACTION_NOT_ACCEPTED | VERSION_CONFLICT: currentVersion | PAYMENT_ALREADY_INITIATED: a Safe "
					+ "Payment is PENDING or held, paymentId | PAYMENT_METHOD_UNAVAILABLE: reason (FREE_ITEM, "
					+ "SELLER_HAS_NO_PAYOUT_ACCOUNT, NO_PROVIDER_AVAILABLE)")
	@ApiResponse(responseCode = "422", description = "SAFE_PAYMENT_LIMIT: price outside 10 000-50 000 000 VND")
	public PaymentOptions choose(@PathVariable UUID transactionId,
			@Valid @RequestBody ChoosePaymentMethodRequest request) {
		return methods.choose(CurrentUser.requireId(), transactionId, request.method(), request.version());
	}

	@Operation(operationId = "issueVietQr",
			summary = "Issue a dynamic VietQR to the seller's account with memo HL-<code> (UC-PM-03, FR-PM-03)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/transactions/{transactionId}/payments/vietqr")
	@ApiResponse(responseCode = "201", description = "QR_ISSUED; Location points to the payment")
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the buyer")
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "TRANSACTION_NOT_ACCEPTED | PAYMENT_ALREADY_INITIATED: paymentId "
					+ "| PAYMENT_METHOD_UNAVAILABLE: reason METHOD_NOT_CHOSEN or SELLER_HAS_NO_PAYOUT_ACCOUNT")
	@ApiResponse(responseCode = "503", description = "PAYOUT_ACCOUNT_UNAVAILABLE: server without its account key")
	public ResponseEntity<VietQrIssuedResponse> issueVietQr(@PathVariable UUID transactionId,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey) {
		VietQrService.IssuedQr issued = vietQr.issue(CurrentUser.requireId(), transactionId);
		return ResponseEntity.created(location(issued.payment())).body(VietQrIssuedResponse.of(issued));
	}

	@Operation(operationId = "startSafePayment",
			summary = "Start a Safe Payment of price + 2 % at the provider; open paymentUrl (UC-PM-05, FR-PM-04)")
	@Idempotent
	@Parameter(name = HeaderNames.IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
			description = IDEMPOTENCY_KEY_DESCRIPTION)
	@PostMapping("/transactions/{transactionId}/payments/safe")
	@ApiResponse(responseCode = "201", description = "PENDING for 15 minutes; Location points to the payment")
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the buyer")
	@ApiResponse(responseCode = "404", description = "TRANSACTION_NOT_FOUND")
	@ApiResponse(responseCode = "409",
			description = "TRANSACTION_NOT_ACCEPTED | PAYMENT_ALREADY_INITIATED: paymentId, "
					+ "use its link | PAYMENT_METHOD_UNAVAILABLE: reason METHOD_NOT_CHOSEN or NO_PROVIDER_AVAILABLE")
	@ApiResponse(responseCode = "422", description = "SAFE_PAYMENT_LIMIT: minVnd, maxVnd")
	@ApiResponse(responseCode = "503", description = "GATEWAY_UNAVAILABLE: try later, or pay in cash or by VietQR")
	public ResponseEntity<SafePaymentStartedResponse> startSafePayment(@PathVariable UUID transactionId,
			@RequestHeader(HeaderNames.IDEMPOTENCY_KEY) UUID idempotencyKey, HttpServletRequest http) {
		Payment payment = safePayments.start(CurrentUser.requireId(), transactionId, http.getRemoteAddr());
		return ResponseEntity.created(location(payment)).body(SafePaymentStartedResponse.of(payment));
	}

	@Operation(operationId = "confirmTransferReceived",
			summary = "The seller confirms the VietQR transfer arrived: CONFIRMED_BY_SELLER (UC-PM-04)")
	@PostMapping("/payments/{paymentId}/confirm-received")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "403", description = "ACCESS_DENIED: not the seller")
	@ApiResponse(responseCode = "404", description = "PAYMENT_NOT_FOUND: unknown or not the caller's")
	@ApiResponse(responseCode = "409", description = "PAYMENT_STATUS_CONFLICT: status, the QR is not QR_ISSUED")
	public PaymentDetail confirmReceived(@PathVariable UUID paymentId) {
		UUID me = CurrentUser.requireId();
		vietQr.confirmReceived(me, paymentId);
		return queries.detail(me, paymentId);
	}

	@Operation(operationId = "listPayments", summary = "My payments as buyer or seller, newest first (UC-PM-06, A25)")
	@GetMapping("/payments")
	public CursorPage<PaymentHistoryItem> list(
			@Parameter(description = "PAYER (I paid) or PAYEE (I received); both when omitted") @RequestParam(
					required = false) @Nullable PaymentRole role,
			@RequestParam(required = false) @Nullable String cursor,
			@RequestParam(required = false) @Nullable Integer limit) {
		return queries.history(CurrentUser.requireId(), role, cursor, limit);
	}

	@Operation(operationId = "getPayment",
			summary = "One receipt: amount, fee, total, method, provider, status, times, refund, payout (FR-PM-10)")
	@GetMapping("/payments/{paymentId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "PAYMENT_NOT_FOUND: unknown or not the caller's")
	public PaymentDetail detail(@PathVariable UUID paymentId) {
		return queries.detail(CurrentUser.requireId(), paymentId);
	}

	private static URI location(Payment payment) {
		return URI.create(ApiPaths.PAYMENTS_BASE + "/" + payment.getId());
	}

}

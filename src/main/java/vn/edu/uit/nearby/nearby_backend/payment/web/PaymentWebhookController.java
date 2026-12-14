package vn.edu.uit.nearby.nearby_backend.payment.web;

import java.io.IOException;
import java.time.Clock;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import vn.edu.uit.nearby.nearby_backend.payment.application.CallbackService;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackReply;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackRequest;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;

/**
 * UC-PM-07 (FR-PM-05, NFR-32): the providers' callbacks. Public, without a token: the
 * provider's signature protects them, and the answer is in the provider's own format
 * (VNPAY {@code RspCode}), never an RFC 9457 body. VNPAY calls with GET, other providers
 * POST.
 */
@Tag(name = "Payment callbacks", description = "Provider IPN callbacks (FR-PM-05); for the providers, not the app")
@RestController
@RequestMapping(ApiPaths.PAYMENT_WEBHOOKS_BASE)
@SecurityRequirements
public class PaymentWebhookController {

	/**
	 * Credentials of ours that must never be stored with a callback.
	 */
	private static final Set<String> DROPPED_HEADERS = Set.of("authorization", "cookie");

	private final CallbackService callbacks;

	private final Clock clock;

	public PaymentWebhookController(CallbackService callbacks, Clock clock) {
		this.callbacks = callbacks;
		this.clock = clock;
	}

	@Operation(operationId = "receivePaymentCallbackGet",
			summary = "Provider callback sent as GET with signed query parameters (VNPAY IPN)")
	@GetMapping("/{provider}")
	@ApiResponse(responseCode = "200", description = "The provider's reply, e.g. {\"RspCode\":\"00\"}")
	@ApiResponse(responseCode = "404", description = "PAYMENT_PROVIDER_UNKNOWN")
	public ResponseEntity<String> receiveGet(@PathVariable String provider, HttpServletRequest http)
			throws IOException {
		return answer(callbacks.handle(provider, callbackOf(http)));
	}

	@Operation(operationId = "receivePaymentCallbackPost",
			summary = "Provider callback sent as POST with a signed body (SANDBOX and later providers)")
	@PostMapping("/{provider}")
	@ApiResponse(responseCode = "200", description = "The provider's reply")
	@ApiResponse(responseCode = "404", description = "PAYMENT_PROVIDER_UNKNOWN")
	public ResponseEntity<String> receivePost(@PathVariable String provider, HttpServletRequest http)
			throws IOException {
		return answer(callbacks.handle(provider, callbackOf(http)));
	}

	private CallbackRequest callbackOf(HttpServletRequest http) throws IOException {
		Map<String, String> headers = new HashMap<>();
		for (String name : Collections.list(http.getHeaderNames())) {
			String lower = name.toLowerCase(Locale.ROOT);
			if (!DROPPED_HEADERS.contains(lower)) {
				headers.put(lower, http.getHeader(name));
			}
		}
		return new CallbackRequest(http.getMethod(), http.getQueryString(), http.getInputStream().readAllBytes(),
				headers, http.getRemoteAddr(), clock.instant());
	}

	private static ResponseEntity<String> answer(CallbackReply reply) {
		return ResponseEntity.status(reply.httpStatus())
			.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
			.body(reply.body());
	}

}

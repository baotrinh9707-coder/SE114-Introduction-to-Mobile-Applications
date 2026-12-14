package vn.edu.uit.nearby.nearby_backend.payment.application.gateway;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;

/**
 * The provider-neutral port of ADR-15: one adapter per provider of SRS
 * {@code tab:providers}. Amounts are whole VND here; each adapter converts to its
 * provider's unit (VNPAY × 100). Every call that leaves the machine throws
 * {@code ServiceUnavailableException(GATEWAY_UNAVAILABLE)} when the provider fails or
 * times out.
 */
public interface PaymentGateway {

	/**
	 * The code stored in {@code payments.provider}, such as {@code VNPAY}.
	 */
	String provider();

	/**
	 * False when the adapter lacks its settings or secrets; it then takes no payment and
	 * rejects every callback.
	 */
	boolean isConfigured();

	/**
	 * UC-PM-05 steps 4-5: the provider's payment page for the buyer.
	 */
	String createOrder(OrderRequest request);

	/**
	 * FR-PM-05: the status query used when no callback arrived.
	 */
	OrderStatus queryOrder(OrderQuery query);

	/**
	 * FR-PM-08: a full refund of a paid order.
	 */
	RefundAttempt refund(RefundCall call);

	/**
	 * Checks the provider's own signature over the raw request and reads the event; never
	 * changes anything (NFR-32).
	 */
	CallbackVerdict parseCallback(CallbackRequest request);

	/**
	 * The answer the provider expects, in its own format (VNPAY {@code RspCode}).
	 */
	CallbackReply reply(CallbackOutcome outcome);

	/**
	 * @param orderId our payment code, sent as the provider's order reference
	 * @param buyerIp the buyer's address, which some providers require
	 */
	record OrderRequest(String orderId, long totalVnd, String description, String buyerIp, Instant createdAt,
			Instant expiresAt) {

	}

	/**
	 * @param gatewayTxnId the provider's transaction id when it has one
	 */
	record OrderQuery(String orderId, Instant createdAt, @Nullable String gatewayTxnId) {

	}

	/**
	 * @param amountVnd what the provider says was paid, when it says
	 */
	record OrderStatus(State state, @Nullable String gatewayTxnId, @Nullable Long amountVnd,
			@Nullable String failureCode) {

		public OrderStatus {
			Objects.requireNonNull(state, "state");
		}

		public enum State {

			PAID, PENDING, FAILED, NOT_FOUND

		}

	}

	/**
	 * @param refundCode our unique id of this refund, for providers that need one
	 * @param requestedBy who asked, {@code system} when automatic
	 */
	record RefundCall(String orderId, String gatewayTxnId, long amountVnd, Instant paymentCreatedAt, String refundCode,
			String requestedBy) {

	}

	/**
	 * One callback as it arrived: VNPAY sends a GET with a query string, other providers
	 * a JSON POST.
	 */
	record CallbackRequest(String httpMethod, @Nullable String rawQuery, byte[] body, Map<String, String> headers,
			@Nullable String sourceIp, Instant receivedAt) {

		public CallbackRequest {
			body = body == null ? new byte[0] : body.clone();
			headers = Map.copyOf(headers);
		}

		/**
		 * What {@code payment_webhook_events.raw_payload} keeps: the query string of a
		 * GET, the body otherwise.
		 */
		public String rawPayload() {
			String query = rawQuery;
			if (query != null && !query.isEmpty()) {
				return query;
			}
			return new String(body, StandardCharsets.UTF_8);
		}

	}

	/**
	 * What a verified callback says.
	 *
	 * @param eventId the provider's unique id of this callback, or its transaction id
	 * @param paidAt the payment time when the provider signs it (NFR-32)
	 */
	record CallbackEvent(String eventId, Kind kind, String orderId, long amountVnd, @Nullable String gatewayTxnId,
			@Nullable String failureCode, @Nullable Instant paidAt) {

		public enum Kind {

			PAYMENT_SUCCESS, PAYMENT_FAILED

		}

	}

	sealed interface CallbackVerdict permits Verified, Rejected {

	}

	record Verified(CallbackEvent event) implements CallbackVerdict {

	}

	/**
	 * @param eventId what could be read of the event id, for the stored row
	 */
	record Rejected(String reason, @Nullable String eventId) implements CallbackVerdict {

	}

	enum CallbackOutcome {

		APPLIED, DUPLICATE, IGNORED, ORDER_NOT_FOUND, AMOUNT_MISMATCH, INVALID_SIGNATURE, ERROR

	}

	record CallbackReply(int httpStatus, String body) {

	}

}

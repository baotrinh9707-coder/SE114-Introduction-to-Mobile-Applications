package vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

/**
 * The in-process provider for local runs and tests (plan "Providers"; never enabled in
 * production). Nothing is paid: the developer, or a test, plays the provider by posting a
 * JSON callback signed with HMAC-SHA256 of the raw body in {@value #SIGNATURE_HEADER}
 * (docs/setup-local.md 10.3). Status queries answer PENDING and refunds complete at once
 * unless a test scripts another answer.
 */
public class SandboxPaymentGateway implements PaymentGateway {

	public static final String SIGNATURE_HEADER = "x-sandbox-signature";

	private final PaymentProperties properties;

	private final JsonMapper json;

	private final Map<String, OrderStatus> scriptedOrders = new ConcurrentHashMap<>();

	private final Deque<RefundAttempt> scriptedRefunds = new ArrayDeque<>();

	private volatile boolean unavailable;

	public SandboxPaymentGateway(PaymentProperties properties, JsonMapper json) {
		this.properties = properties;
		this.json = json;
	}

	@Override
	public String provider() {
		return PaymentProperties.SANDBOX;
	}

	@Override
	public boolean isConfigured() {
		return properties.isEnabled(PaymentProperties.SANDBOX);
	}

	@Override
	public String createOrder(OrderRequest request) {
		requireAvailable();
		return properties.providers().sandbox().payUrl() + "?order=" + request.orderId() + "&amount="
				+ request.totalVnd();
	}

	@Override
	public OrderStatus queryOrder(OrderQuery query) {
		requireAvailable();
		return scriptedOrders.getOrDefault(query.orderId(),
				new OrderStatus(OrderStatus.State.PENDING, null, null, null));
	}

	@Override
	public RefundAttempt refund(RefundCall call) {
		synchronized (scriptedRefunds) {
			RefundAttempt scripted = scriptedRefunds.pollFirst();
			return scripted != null ? scripted : RefundAttempt.done("SBX-RF-" + call.refundCode());
		}
	}

	@Override
	public CallbackVerdict parseCallback(CallbackRequest request) {
		String signature = request.headers().get(SIGNATURE_HEADER);
		JsonNode body;
		try {
			body = json.readTree(request.body());
		}
		catch (JacksonException ex) {
			return new Rejected("MALFORMED", null);
		}
		String transactionNo = text(body, "transactionNo");
		if (!isConfigured() || !Hmac.matches(sign(request.body()), signature)) {
			return new Rejected("INVALID_SIGNATURE", transactionNo);
		}
		String orderId = text(body, "orderId");
		JsonNode amount = body.get("amount");
		if (orderId == null || transactionNo == null || amount == null || !amount.canConvertToLong()) {
			return new Rejected("MALFORMED", transactionNo);
		}
		boolean paid = "PAID".equals(text(body, "status"));
		String paidAt = text(body, "paidAt");
		return new Verified(new CallbackEvent(transactionNo,
				paid ? CallbackEvent.Kind.PAYMENT_SUCCESS : CallbackEvent.Kind.PAYMENT_FAILED, orderId, amount.asLong(),
				transactionNo, paid ? null : text(body, "failureCode"), paidAt == null ? null : Instant.parse(paidAt)));
	}

	@Override
	public CallbackReply reply(CallbackOutcome outcome) {
		int status = switch (outcome) {
			case APPLIED, DUPLICATE, IGNORED -> 200;
			case INVALID_SIGNATURE -> 401;
			case ORDER_NOT_FOUND -> 404;
			case AMOUNT_MISMATCH -> 422;
			case ERROR -> 500;
		};
		String result = outcome == CallbackOutcome.INVALID_SIGNATURE ? "REJECTED" : outcome.name();
		return new CallbackReply(status, "{\"result\":\"" + result + "\"}");
	}

	public String sign(byte[] body) {
		return Hmac.hex(Hmac.SHA256, properties.providers().sandbox().secret(), body);
	}

	/**
	 * Test hook: what the status query answers for this order.
	 */
	public void scriptOrder(String orderId, OrderStatus status) {
		scriptedOrders.put(orderId, status);
	}

	/**
	 * Test hook: the next refund answers, in order; afterwards refunds complete.
	 */
	public void scriptRefunds(RefundAttempt... attempts) {
		synchronized (scriptedRefunds) {
			scriptedRefunds.addAll(List.of(attempts));
		}
	}

	/**
	 * Test hook: order creation and status queries fail with GATEWAY_UNAVAILABLE.
	 */
	public void setUnavailable(boolean value) {
		unavailable = value;
	}

	public void reset() {
		scriptedOrders.clear();
		synchronized (scriptedRefunds) {
			scriptedRefunds.clear();
		}
		unavailable = false;
	}

	private void requireAvailable() {
		if (unavailable) {
			throw new ServiceUnavailableException(ErrorCodes.GATEWAY_UNAVAILABLE,
					"The payment provider is unavailable; try again later or pay in cash or by VietQR.");
		}
	}

	private static @Nullable String text(JsonNode body, String field) {
		JsonNode node = body.get(field);
		return node == null || node.isNull() ? null : node.asString();
	}

}

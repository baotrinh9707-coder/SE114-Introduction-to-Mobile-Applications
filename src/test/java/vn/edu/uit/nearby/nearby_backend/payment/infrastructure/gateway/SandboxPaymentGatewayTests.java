package vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackRequest;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderQuery;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderRequest;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderStatus;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.Rejected;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.RefundCall;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

@DisplayName("SandboxPaymentGateway: the in-process provider keeps the contract")
class SandboxPaymentGatewayTests extends PaymentGatewayContractTests {

	private final SandboxPaymentGateway sandbox = new SandboxPaymentGateway(properties(List.of("SANDBOX")),
			JsonMapper.builder().build());

	static PaymentProperties properties(List<String> enabled) {
		return new PaymentProperties(null, enabled, "SANDBOX",
				new PaymentProperties.Providers(
						new PaymentProperties.Sandbox("sandbox-secret", "https://sandbox.nearby.local/pay", true, null),
						new PaymentProperties.Vnpay(null, null, "https://pay", "https://api", "nearby://r", "127.0.0.1",
								Duration.ofSeconds(1), true, null)));
	}

	@Override
	PaymentGateway gateway() {
		return sandbox;
	}

	@Override
	CallbackRequest signed(String orderId, long amountVnd, String transactionNo, boolean paid) {
		String body = "{\"orderId\":\"" + orderId + "\",\"transactionNo\":\"" + transactionNo + "\",\"amount\":"
				+ amountVnd + ",\"status\":\"" + (paid ? "PAID" : "FAILED") + "\",\"failureCode\":\"51\""
				+ ",\"paidAt\":\"2026-12-01T03:00:00Z\"}";
		return request(body, sandbox.sign(body.getBytes(StandardCharsets.UTF_8)));
	}

	@Override
	CallbackRequest withAmountChangedAfterSigning(CallbackRequest signed, long amountVnd) {
		String body = new String(signed.body(), StandardCharsets.UTF_8).replace("\"amount\":" + TOTAL,
				"\"amount\":" + amountVnd);
		return request(body, signed.headers().get(SandboxPaymentGateway.SIGNATURE_HEADER));
	}

	@Override
	CallbackRequest withForeignSignature(CallbackRequest signed) {
		return request(new String(signed.body(), StandardCharsets.UTF_8),
				Hmac.hex(Hmac.SHA256, "another-secret", signed.body()));
	}

	private static CallbackRequest request(String body, String signature) {
		return new CallbackRequest("POST", null, body.getBytes(StandardCharsets.UTF_8),
				Map.of(SandboxPaymentGateway.SIGNATURE_HEADER, signature), "127.0.0.1", Instant.now());
	}

	@Test
	@DisplayName("malformed or incomplete bodies are rejected; a disabled sandbox rejects everything")
	void malformed() {
		assertThat(sandbox.parseCallback(request("not json", "x"))).isInstanceOf(Rejected.class);
		String noOrder = "{\"transactionNo\":\"T\",\"amount\":1}";
		assertThat(sandbox.parseCallback(request(noOrder, sandbox.sign(noOrder.getBytes(StandardCharsets.UTF_8)))))
			.isInstanceOf(Rejected.class);
		SandboxPaymentGateway disabled = new SandboxPaymentGateway(properties(List.of()), JsonMapper.builder().build());
		assertThat(disabled.isConfigured()).isFalse();
		assertThat(disabled.parseCallback(signed(ORDER, TOTAL, "T", true))).isInstanceOf(Rejected.class);
	}

	@Test
	@DisplayName("orders, scripted queries and refunds; unavailable means 503 GATEWAY_UNAVAILABLE")
	void scripted() {
		Instant now = Instant.now();
		assertThat(sandbox.createOrder(new OrderRequest(ORDER, TOTAL, "x", "1.1.1.1", now, now)))
			.contains("order=" + ORDER, "amount=" + TOTAL);
		assertThat(sandbox.queryOrder(new OrderQuery(ORDER, now, null)).state()).isEqualTo(OrderStatus.State.PENDING);
		sandbox.scriptRefunds(RefundAttempt.failed("95"));
		RefundCall call = new RefundCall(ORDER, "T", TOTAL, now, "R1", "system");
		assertThat(sandbox.refund(call).outcome()).isEqualTo(RefundAttempt.Outcome.FAILED);
		assertThat(sandbox.refund(call).outcome()).isEqualTo(RefundAttempt.Outcome.DONE);
		sandbox.setUnavailable(true);
		assertThatThrownBy(() -> sandbox.queryOrder(new OrderQuery(ORDER, now, null)))
			.isInstanceOf(ServiceUnavailableException.class);
		sandbox.reset();
		assertThat(sandbox.reply(CallbackOutcome.INVALID_SIGNATURE).httpStatus()).isEqualTo(401);
		assertThat(sandbox.reply(CallbackOutcome.ERROR).httpStatus()).isEqualTo(500);
	}

}

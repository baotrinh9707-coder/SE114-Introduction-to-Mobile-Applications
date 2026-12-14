package vn.edu.uit.nearby.nearby_backend.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static vn.edu.uit.nearby.nearby_backend.payment.application.PaymentFlowIntegrationTests.assertCode;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties.Providers;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties.Sandbox;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties.Vnpay;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGatewayRegistry;

@DisplayName("Provider registry and account key (ADR-15, FR-PM-02, NFR-14)")
class PaymentConfigurationTests {

	private static PaymentProperties properties(String aesKey, List<String> enabled, String defaultProvider,
			boolean vnpayAcceptsNew) {
		return new PaymentProperties(aesKey, enabled, defaultProvider, new Providers(
				new Sandbox("s", "https://sandbox", true, List.of("10.0.0.1")),
				new Vnpay("TMN", "SECRET", "p", "a", "r", "ip", Duration.ofSeconds(1), vnpayAcceptsNew, List.of())));
	}

	private static PaymentGateway gateway(String code, boolean configured) {
		PaymentGateway gateway = mock(PaymentGateway.class);
		when(gateway.provider()).thenReturn(code);
		when(gateway.isConfigured()).thenReturn(configured);
		return gateway;
	}

	@Test
	@DisplayName("a new Safe Payment goes to the default provider while it is enabled and accepts new payments")
	void newPayments() {
		List<PaymentGateway> gateways = List.of(gateway("VNPAY", true), gateway("SANDBOX", true));

		assertThat(
				new PaymentGatewayRegistry(gateways, properties(null, List.of("VNPAY"), "VNPAY", true)).forNewPayment())
			.map(PaymentGateway::provider)
			.contains("VNPAY");
		assertThat(new PaymentGatewayRegistry(gateways, properties(null, List.of("VNPAY"), "VNPAY", false))
			.forNewPayment()).isEmpty();
	}

	@Test
	@DisplayName("a provider turned off for new payments still answers callbacks and refunds of its payments; an "
			+ "unconfigured one is unknown")
	void existingPayments() {
		PaymentGatewayRegistry registry = new PaymentGatewayRegistry(
				List.of(gateway("VNPAY", true), gateway("SANDBOX", false)),
				properties(null, List.of("VNPAY"), "VNPAY", false));

		assertThat(registry.forCallback("vnpay").provider()).isEqualTo("VNPAY");
		assertThat(registry.forPayment("VNPAY").provider()).isEqualTo("VNPAY");
		assertCode(() -> registry.forCallback("sandbox"), "PAYMENT_PROVIDER_UNKNOWN");
		assertCode(() -> registry.forPayment("SANDBOX"), "PAYMENT_METHOD_UNAVAILABLE");
		assertThat(registry.isAllowedSource("VNPAY", "1.2.3.4")).isTrue();
		assertThat(registry.isAllowedSource("SANDBOX", "1.2.3.4")).isFalse();
		assertThat(registry.isAllowedSource("SANDBOX", "10.0.0.1")).isTrue();
		assertThat(registry.isAllowedSource("MOMO", "1.2.3.4")).isTrue();
	}

	@Test
	@DisplayName("without PAYMENT_AES_KEY the app starts and payout accounts answer 503 PAYOUT_ACCOUNT_UNAVAILABLE")
	void noKey() {
		PayoutAccountKey key = new PayoutAccountKey(properties(" ", List.of(), "SANDBOX", true));

		assertThat(key.isConfigured()).isFalse();
		assertThat(key.cipher()).isEmpty();
		assertCode(key::requireCipher, "PAYOUT_ACCOUNT_UNAVAILABLE");
		assertThat(new PayoutAccountKey(
				properties("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", List.of(), "SANDBOX", true))
			.isConfigured()).isTrue();
	}

}

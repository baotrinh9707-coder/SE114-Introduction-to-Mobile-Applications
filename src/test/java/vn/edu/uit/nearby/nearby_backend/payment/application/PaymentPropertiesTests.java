package vn.edu.uit.nearby.nearby_backend.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties.Providers;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties.Sandbox;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties.Vnpay;

@DisplayName("PaymentProperties: the app starts without VNPAY and fails fast when VNPAY is half configured")
class PaymentPropertiesTests {

	static Providers providers(String tmnCode, String secret) {
		return new Providers(new Sandbox("sandbox-secret", "https://sandbox.nearby.local/pay", true, null),
				new Vnpay(tmnCode, secret, "https://pay", "https://api", "nearby://payment-result", "127.0.0.1",
						Duration.ofSeconds(10), true, Arrays.asList(" 1.2.3.4 ", "", null)));
	}

	@Test
	@DisplayName("codes are trimmed and upper-cased; blank IPs are dropped")
	void normalised() {
		PaymentProperties properties = new PaymentProperties(null, Arrays.asList(" sandbox", "", "vnpay", "VNPAY"),
				"vnpay ", providers("TMN", "SECRET"));

		assertThat(properties.enabledProviders()).containsExactly("SANDBOX", "VNPAY");
		assertThat(properties.defaultProvider()).isEqualTo("VNPAY");
		assertThat(properties.isEnabled("VNPAY")).isTrue();
		assertThat(properties.providers().vnpay().allowedIps()).containsExactly("1.2.3.4");
		assertThat(properties.providers().sandbox().allowedIps()).isEmpty();
	}

	@Test
	@DisplayName("VNPAY enabled without its terminal code or secret: the app refuses to start")
	void vnpayNeedsSecrets() {
		assertThatThrownBy(() -> new PaymentProperties(null, List.of("VNPAY"), "VNPAY", providers("", "")))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("VNPAY_HASH_SECRET");
		assertThatThrownBy(() -> new PaymentProperties(null, List.of("VNPAY"), "VNPAY", providers("TMN", null)))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("SANDBOX only, VNPAY empty: fine (local default)")
	void sandboxOnly() {
		PaymentProperties properties = new PaymentProperties(null, List.of("SANDBOX"), null, providers(null, null));

		assertThat(properties.defaultProvider()).isEqualTo("SANDBOX");
		assertThat(properties.isEnabled("VNPAY")).isFalse();
	}

	@Test
	@DisplayName("the default provider must be enabled")
	void defaultMustBeEnabled() {
		assertThatThrownBy(() -> new PaymentProperties(null, List.of("SANDBOX"), "VNPAY", providers("T", "S")))
			.isInstanceOf(IllegalStateException.class);
		assertThat(new PaymentProperties(null, null, "SANDBOX", providers(null, null)).enabledProviders()).isEmpty();
	}

}

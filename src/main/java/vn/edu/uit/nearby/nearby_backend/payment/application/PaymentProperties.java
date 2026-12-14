package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Payment configuration that is not a runtime parameter (plan "Parameters"): the AES key
 * of payout account numbers, the enabled providers and their settings and secrets. Every
 * secret comes from the environment (NFR-14). The app starts without the AES key and
 * without VNPAY; saving a payout account then answers 503 and only the providers that are
 * configured can be enabled.
 *
 * @param aesKey base64 of 32 bytes ({@code PAYMENT_AES_KEY}); blank when not configured
 * @param enabledProviders provider codes such as {@code SANDBOX,VNPAY}
 * @param defaultProvider the provider of a new Safe Payment
 */
@ConfigurationProperties("app.payment")
public record PaymentProperties(@Nullable String aesKey, List<String> enabledProviders, String defaultProvider,
		Providers providers) {

	public static final String SANDBOX = "SANDBOX";

	public static final String VNPAY = "VNPAY";

	public PaymentProperties {
		enabledProviders = enabledProviders == null ? List.of()
				: enabledProviders.stream()
					.filter(code -> code != null && !code.isBlank())
					.map(code -> code.trim().toUpperCase(Locale.ROOT))
					.distinct()
					.toList();
		defaultProvider = Objects.requireNonNullElse(defaultProvider, SANDBOX).trim().toUpperCase(Locale.ROOT);
		if (!enabledProviders.isEmpty() && !enabledProviders.contains(defaultProvider)) {
			throw new IllegalStateException(
					"app.payment.default-provider " + defaultProvider + " must be one of " + enabledProviders);
		}
		providers = Objects.requireNonNull(providers, "app.payment.providers");
		if (enabledProviders.contains(VNPAY)) {
			providers.vnpay().requireConfigured();
		}
	}

	public boolean isEnabled(String provider) {
		return enabledProviders.contains(provider);
	}

	public record Providers(Sandbox sandbox, Vnpay vnpay) {

	}

	/**
	 * The in-process provider for local runs and tests (never enabled in production).
	 *
	 * @param secret HMAC-SHA256 key of the simulated callbacks
	 */
	public record Sandbox(String secret, String payUrl, boolean acceptNewPayments, List<String> allowedIps) {

		public Sandbox {
			allowedIps = cleaned(allowedIps);
		}

	}

	/**
	 * VNPAY (priority 1, SRS {@code tab:providers}).
	 *
	 * @param tmnCode terminal code {@code vnp_TmnCode}, not secret
	 * @param hashSecret {@code vnp_HashSecret}, signs every request and callback
	 * (HMAC-SHA512)
	 * @param serverIp the {@code vnp_IpAddr} sent with querydr and refund
	 * @param allowedIps callback source addresses; empty accepts any (the signature still
	 * decides)
	 */
	public record Vnpay(@Nullable String tmnCode, @Nullable String hashSecret, String payUrl, String apiUrl,
			String returnUrl, String serverIp, Duration timeout, boolean acceptNewPayments, List<String> allowedIps) {

		public Vnpay {
			allowedIps = cleaned(allowedIps);
		}

		void requireConfigured() {
			if (tmnCode == null || tmnCode.isBlank() || hashSecret == null || hashSecret.isBlank()) {
				throw new IllegalStateException(
						"VNPAY is enabled but VNPAY_TMN_CODE or VNPAY_HASH_SECRET is empty (docs/setup-local.md 10.2)");
			}
		}

	}

	private static List<String> cleaned(@Nullable List<String> values) {
		return values == null ? List.of()
				: values.stream().filter(v -> v != null && !v.isBlank()).map(String::trim).toList();
	}

}

package vn.edu.uit.nearby.nearby_backend.payment.application.gateway;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentProperties;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;

/**
 * The adapters by provider code (ADR-15). A new Safe Payment goes to the default provider
 * when it is enabled and accepts new payments; every later call about a payment (query,
 * refund, callback) uses the payment's own provider, so turning a provider off never
 * strands its payments.
 */
@Component
public class PaymentGatewayRegistry {

	private final Map<String, PaymentGateway> byCode;

	private final PaymentProperties properties;

	public PaymentGatewayRegistry(List<PaymentGateway> gateways, PaymentProperties properties) {
		this.byCode = gateways.stream().collect(Collectors.toMap(PaymentGateway::provider, Function.identity()));
		this.properties = properties;
	}

	/**
	 * @return the gateway of a new Safe Payment, empty when none may take one
	 */
	public Optional<PaymentGateway> forNewPayment() {
		String code = properties.defaultProvider();
		if (!properties.isEnabled(code) || !acceptsNewPayments(code)) {
			return Optional.empty();
		}
		return find(code);
	}

	/**
	 * @throws ConflictException {@code PAYMENT_METHOD_UNAVAILABLE} when the payment's
	 * provider is no longer configured
	 */
	public PaymentGateway forPayment(String provider) {
		return find(provider).orElseThrow(() -> new ConflictException(ErrorCodes.PAYMENT_METHOD_UNAVAILABLE,
				"The payment provider " + provider + " is not configured."));
	}

	/**
	 * @param pathCode the provider in the webhook path, any case
	 * @throws ResourceNotFoundException {@code PAYMENT_PROVIDER_UNKNOWN}
	 */
	public PaymentGateway forCallback(String pathCode) {
		return find(pathCode.toUpperCase(Locale.ROOT)).orElseThrow(
				() -> new ResourceNotFoundException(ErrorCodes.PAYMENT_PROVIDER_UNKNOWN, "Unknown payment provider."));
	}

	/**
	 * Callbacks from outside the provider's allow-list are refused; an empty list allows
	 * any address (the signature still decides, NFR-32).
	 */
	public boolean isAllowedSource(String provider, String sourceIp) {
		List<String> allowed = switch (provider) {
			case PaymentProperties.VNPAY -> properties.providers().vnpay().allowedIps();
			case PaymentProperties.SANDBOX -> properties.providers().sandbox().allowedIps();
			default -> List.of();
		};
		return allowed.isEmpty() || allowed.contains(sourceIp);
	}

	private boolean acceptsNewPayments(String code) {
		return switch (code) {
			case PaymentProperties.VNPAY -> properties.providers().vnpay().acceptNewPayments();
			case PaymentProperties.SANDBOX -> properties.providers().sandbox().acceptNewPayments();
			default -> false;
		};
	}

	private Optional<PaymentGateway> find(String code) {
		return Optional.ofNullable(byCode.get(code)).filter(PaymentGateway::isConfigured);
	}

}

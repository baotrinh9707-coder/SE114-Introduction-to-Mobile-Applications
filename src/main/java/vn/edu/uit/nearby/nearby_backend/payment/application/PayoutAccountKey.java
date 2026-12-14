package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumberCipher;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

/**
 * The account number cipher built from {@code PAYMENT_AES_KEY} (FR-PM-02, NFR-14).
 * Without the key the app still starts and every use answers 503
 * {@code PAYOUT_ACCOUNT_UNAVAILABLE}; a malformed key stops the start-up.
 */
@Component
public class PayoutAccountKey {

	private final @Nullable AccountNumberCipher cipher;

	public PayoutAccountKey(PaymentProperties properties) {
		String key = properties.aesKey();
		this.cipher = key == null || key.isBlank() ? null : AccountNumberCipher.fromBase64(key);
	}

	public boolean isConfigured() {
		return cipher != null;
	}

	public Optional<AccountNumberCipher> cipher() {
		return Optional.ofNullable(cipher);
	}

	/**
	 * @throws ServiceUnavailableException {@code PAYOUT_ACCOUNT_UNAVAILABLE}
	 */
	public AccountNumberCipher requireCipher() {
		return cipher().orElseThrow(() -> new ServiceUnavailableException(ErrorCodes.PAYOUT_ACCOUNT_UNAVAILABLE,
				"Payout accounts are not available on this server yet."));
	}

}

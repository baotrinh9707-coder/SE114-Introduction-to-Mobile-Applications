package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.application.AdminConsoleProperties;
import vn.edu.uit.nearby.nearby_backend.identity.domain.totp.TotpSecretCipher;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

/**
 * The TOTP seed cipher built from {@code ADMIN_TOTP_AES_KEY} (FR-AD-01). Without the key
 * the app still starts and the admin sign-in answers 503 {@code TOTP_UNAVAILABLE}; a
 * malformed key stops the start-up.
 */
@Component
public class TotpKey {

	private final @Nullable TotpSecretCipher cipher;

	public TotpKey(AdminConsoleProperties properties) {
		String key = properties.totpAesKey();
		this.cipher = key == null || key.isBlank() ? null : TotpSecretCipher.fromBase64(key);
	}

	/**
	 * @throws ServiceUnavailableException {@code TOTP_UNAVAILABLE}
	 */
	public TotpSecretCipher requireCipher() {
		if (cipher == null) {
			throw new ServiceUnavailableException(ErrorCodes.TOTP_UNAVAILABLE,
					"The Admin Console sign-in is not configured on this server.");
		}
		return cipher;
	}

}

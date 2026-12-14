package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.identity.application.AdminConsoleProperties;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ServiceUnavailableException;

/**
 * Wiring of {@code ADMIN_TOTP_AES_KEY} (FR-AD-01, docs/setup-local.md section 11).
 */
class TotpKeyTests {

	@Test
	@DisplayName("without the key the app starts and the admin sign-in answers 503 TOTP_UNAVAILABLE")
	void missingKeyIsUnavailable() {
		TotpKey key = new TotpKey(properties(""));

		assertThatThrownBy(key::requireCipher).isInstanceOf(ServiceUnavailableException.class)
			.extracting(ex -> ((BusinessException) ex).getCode())
			.isEqualTo("TOTP_UNAVAILABLE");
	}

	@Test
	@DisplayName("a valid key gives a cipher; a malformed key stops the start-up")
	void validAndMalformedKeys() {
		assertThat(new TotpKey(properties("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=")).requireCipher()).isNotNull();
		assertThatThrownBy(() -> new TotpKey(properties("short"))).isInstanceOf(IllegalStateException.class);
	}

	private static AdminConsoleProperties properties(String key) {
		return new AdminConsoleProperties(key, Duration.ofHours(8), Duration.ofMinutes(30), Duration.ofMinutes(10),
				"Nearby Admin");
	}

}

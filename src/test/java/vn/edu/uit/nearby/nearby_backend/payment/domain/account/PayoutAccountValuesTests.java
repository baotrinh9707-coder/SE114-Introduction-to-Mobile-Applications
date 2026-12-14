package vn.edu.uit.nearby.nearby_backend.payment.domain.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

@DisplayName("Payout account values (FR-PM-02)")
class PayoutAccountValuesTests {

	private static final Instant NOW = Instant.parse("2026-12-01T03:00:00Z");

	private static final AccountNumberCipher CIPHER = AccountNumberCipher
		.fromBase64(Base64.getEncoder().encodeToString(new byte[32]));

	private static final Bank VCB = new Bank("970436", "VCB", "Vietcombank", "Ngân hàng TMCP Ngoại Thương Việt Nam");

	@Nested
	@DisplayName("AccountNumberCipher: AES-256-GCM (PD-4, NFR-14)")
	class Cipher {

		@Test
		@DisplayName("round trip gives the number back")
		void roundTrip() {
			byte[] stored = CIPHER.encrypt(AccountNumber.of("0123456789"));

			assertThat(CIPHER.decrypt(stored).digits()).isEqualTo("0123456789");
			assertThat(stored).hasSize(12 + 10 + 16);
		}

		@Test
		@DisplayName("two encryptions of the same number differ (random IV)")
		void randomIv() {
			assertThat(CIPHER.encrypt(AccountNumber.of("0123456789")))
				.isNotEqualTo(CIPHER.encrypt(AccountNumber.of("0123456789")));
		}

		@Test
		@DisplayName("a changed byte or another key fails instead of giving another number")
		void tamperingFails() {
			byte[] stored = CIPHER.encrypt(AccountNumber.of("0123456789"));
			stored[stored.length - 1] ^= 1;

			assertThatThrownBy(() -> CIPHER.decrypt(stored)).isInstanceOf(IllegalStateException.class);
			byte[] other = new byte[32];
			other[0] = 1;
			assertThatThrownBy(() -> new AccountNumberCipher(other).decrypt(CIPHER.encrypt(AccountNumber.of("123456"))))
				.isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> CIPHER.decrypt(new byte[5])).isInstanceOf(IllegalStateException.class);
		}

		@Test
		@DisplayName("the key must be base64 of exactly 32 bytes")
		void keyShape() {
			assertThatThrownBy(() -> AccountNumberCipher.fromBase64(Base64.getEncoder().encodeToString(new byte[16])))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("PAYMENT_AES_KEY");
			assertThatThrownBy(() -> AccountNumberCipher.fromBase64("not base64!"))
				.isInstanceOf(IllegalStateException.class);
		}

	}

	@Nested
	@DisplayName("AccountNumber")
	class Number {

		@ParameterizedTest
		@ValueSource(strings = { "12345", "12345678901234567890", "12345a", "" })
		@DisplayName("6 to 19 digits only: 400 INVALID_ACCOUNT_NUMBER")
		void invalid(String raw) {
			assertThatThrownBy(() -> AccountNumber.of(raw)).isInstanceOf(InvalidRequestException.class)
				.satisfies(
						ex -> assertThat(((InvalidRequestException) ex).getCode()).isEqualTo("INVALID_ACCOUNT_NUMBER"));
		}

		@Test
		@DisplayName("spaces and dashes are dropped; 6 and 19 digits are accepted")
		void cleaned() {
			assertThat(AccountNumber.of("0123 4567-89").digits()).isEqualTo("0123456789");
			assertThat(AccountNumber.of("123456").digits()).hasSize(6);
			assertThat(AccountNumber.of("1234567890123456789").digits()).hasSize(19);
		}

		@Test
		@DisplayName("it never prints in clear: toString and masked show •••• and the last four digits")
		void masked() {
			AccountNumber number = AccountNumber.of("0123456789");

			assertThat(number.toString()).isEqualTo("•••• 6789").doesNotContain("012345");
			assertThat(number.masked()).isEqualTo("•••• 6789");
			assertThat(number.last4()).isEqualTo("6789");
			assertThat(number).isEqualTo(AccountNumber.of("0123456789"))
				.hasSameHashCodeAs(AccountNumber.of("0123456789"));
		}

	}

	@Nested
	@DisplayName("HolderName: upper case, no accents")
	class Holder {

		@Test
		@DisplayName("\"  Nguyễn  Văn Đức \" becomes \"NGUYEN VAN DUC\"")
		void normalised() {
			assertThat(HolderName.of("  Nguyễn  Văn Đức ").value()).isEqualTo("NGUYEN VAN DUC");
			assertThat(HolderName.of("trần thị đào").value()).isEqualTo("TRAN THI DAO");
		}

		@ParameterizedTest
		@ValueSource(strings = { "", "   ", "NGUYEN 2", "A.B" })
		@DisplayName("digits, punctuation or nothing: 400 VALIDATION_FAILED on accountHolderName")
		void invalid(String raw) {
			assertThatThrownBy(() -> HolderName.of(raw)).isInstanceOf(InvalidRequestException.class);
		}

		@Test
		@DisplayName("at most 100 characters")
		void tooLong() {
			assertThatThrownBy(() -> HolderName.of("A".repeat(101))).isInstanceOf(InvalidRequestException.class);
		}

	}

	@Nested
	@DisplayName("Banks: the NAPAS list (PD-6)")
	class BankList {

		@Test
		@DisplayName("a known BIN is found; an unknown one is 400 INVALID_BANK")
		void lookup() {
			Banks banks = new Banks(List.of(VCB));

			assertThat(banks.require("970436")).isEqualTo(VCB);
			assertThat(banks.all()).containsExactly(VCB);
			assertThatThrownBy(() -> banks.require("999999")).isInstanceOf(InvalidRequestException.class)
				.satisfies(ex -> assertThat(((InvalidRequestException) ex).getCode()).isEqualTo("INVALID_BANK"));
		}

		@Test
		@DisplayName("an empty list or a malformed BIN is a configuration error")
		void configuration() {
			assertThatThrownBy(() -> new Banks(List.of())).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new Bank("97A", "X", "X", "X")).isInstanceOf(IllegalArgumentException.class);
		}

	}

	@Nested
	@DisplayName("PayoutAccount")
	class Account {

		@Test
		@DisplayName("stores the cipher text and last4 only, and locks payouts for 24 hours after the change")
		void opened() {
			PayoutAccount account = PayoutAccount.open(UUID.randomUUID(), VCB, AccountNumber.of("0123456789"),
					HolderName.of("Nguyễn Văn A"), CIPHER, Duration.ofHours(24), NOW);

			assertThat(account.getBankName()).isEqualTo("Vietcombank");
			assertThat(account.getAccountLast4()).isEqualTo("6789");
			assertThat(account.maskedNumber()).isEqualTo("•••• 6789");
			assertThat(new String(account.getAccountNumberEnc(), java.nio.charset.StandardCharsets.ISO_8859_1))
				.doesNotContain("0123456789");
			assertThat(account.number(CIPHER).digits()).isEqualTo("0123456789");
			assertThat(account.getPayoutLockedUntil()).isEqualTo(NOW.plus(Duration.ofHours(24)));
		}

		@Test
		@DisplayName("FR-PM-02 acceptance: unusable for payouts until the lock ends, and once deactivated")
		void lock() {
			PayoutAccount account = PayoutAccount.open(UUID.randomUUID(), VCB, AccountNumber.of("0123456789"),
					HolderName.of("A"), CIPHER, Duration.ofHours(24), NOW);

			assertThat(account.isUsableForPayout(NOW.plus(Duration.ofHours(24)).minusMillis(1))).isFalse();
			assertThat(account.isUsableForPayout(NOW.plus(Duration.ofHours(24)))).isTrue();
			account.deactivate(NOW);
			assertThat(account.isUsableForPayout(NOW.plus(Duration.ofDays(2)))).isFalse();
			assertThat(account.isActive()).isFalse();
		}

		@Test
		@DisplayName("without a lock the account is usable at once")
		void noLock() {
			PayoutAccount account = PayoutAccount.open(UUID.randomUUID(), VCB, AccountNumber.of("0123456789"),
					HolderName.of("A"), CIPHER, Duration.ZERO, NOW);

			assertThat(account.getPayoutLockedUntil()).isNull();
			assertThat(account.isUsableForPayout(NOW)).isTrue();
		}

	}

}

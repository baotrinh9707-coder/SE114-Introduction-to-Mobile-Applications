package vn.edu.uit.nearby.nearby_backend.identity.domain.totp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * TOTP of FR-AD-01 (RFC 6238, seed encrypted with AES-256-GCM).
 */
class TotpTests {

	/** The SHA-1 seed of RFC 6238 appendix B. */
	private static final byte[] RFC_SEED = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

	@Nested
	@DisplayName("TotpGenerator")
	class Generator {

		@ParameterizedTest(name = "T = {0} s gives {1}")
		@DisplayName("FR-AD-01: RFC 6238 appendix B SHA-1 vectors, truncated to 6 digits")
		@CsvSource({ "59, 287082", "1111111109, 081804", "1111111111, 050471", "1234567890, 005924",
				"2000000000, 279037", "20000000000, 353130" })
		void matchesTheRfcVectors(long epochSeconds, String code) {
			long step = TotpGenerator.stepAt(Instant.ofEpochSecond(epochSeconds));

			assertThat(TotpGenerator.codeAt(RFC_SEED, step)).isEqualTo(code);
		}

		@Test
		@DisplayName("a step lasts 30 s: 0..29 is step 0, 30 is step 1")
		void stepsAreThirtySeconds() {
			assertThat(TotpGenerator.stepAt(Instant.ofEpochSecond(29))).isZero();
			assertThat(TotpGenerator.stepAt(Instant.ofEpochSecond(30))).isOne();
		}

	}

	@Nested
	@DisplayName("TotpVerifier")
	class Verifier {

		private final Instant now = Instant.ofEpochSecond(1_111_111_111);

		private final long step = TotpGenerator.stepAt(now);

		@Test
		@DisplayName("plan R16: the current step and one step of drift on either side are accepted")
		void acceptsOneStepOfDrift() {
			assertThat(TotpVerifier.matchingStep(RFC_SEED, TotpGenerator.codeAt(RFC_SEED, step), now, null))
				.hasValue(step);
			assertThat(TotpVerifier.matchingStep(RFC_SEED, TotpGenerator.codeAt(RFC_SEED, step - 1), now, null))
				.hasValue(step - 1);
			assertThat(TotpVerifier.matchingStep(RFC_SEED, TotpGenerator.codeAt(RFC_SEED, step + 1), now, null))
				.hasValue(step + 1);
		}

		@Test
		@DisplayName("plan R16: two steps (60 s) of drift are refused")
		void refusesTwoStepsOfDrift() {
			assertThat(TotpVerifier.matchingStep(RFC_SEED, TotpGenerator.codeAt(RFC_SEED, step - 2), now, null))
				.isEmpty();
			assertThat(TotpVerifier.matchingStep(RFC_SEED, TotpGenerator.codeAt(RFC_SEED, step + 2), now, null))
				.isEmpty();
		}

		@Test
		@DisplayName("plan R16: a code of a step already used is a replay and refused")
		void refusesReplay() {
			String code = TotpGenerator.codeAt(RFC_SEED, step);

			assertThat(TotpVerifier.matchingStep(RFC_SEED, code, now, step)).isEmpty();
			assertThat(TotpVerifier.matchingStep(RFC_SEED, code, now, step - 1)).hasValue(step);
		}

		@ParameterizedTest
		@DisplayName("ADM field rule: anything but 6 digits is refused")
		@CsvSource(value = { "NULL", "''", "12345", "1234567", "12345a" }, nullValues = "NULL")
		void refusesMalformedCodes(String code) {
			assertThat(TotpVerifier.matchingStep(RFC_SEED, code, now, null)).isEmpty();
		}

	}

	@Nested
	@DisplayName("TotpSecret and Base32")
	class Secrets {

		@ParameterizedTest
		@DisplayName("RFC 4648 base32 test vectors, without padding")
		@CsvSource({ "f, MY", "fo, MZXQ", "foo, MZXW6", "foob, MZXW6YQ", "fooba, MZXW6YTB", "foobar, MZXW6YTBOI" })
		void base32MatchesRfc4648(String text, String encoded) {
			assertThat(Base32.encode(text.getBytes(StandardCharsets.US_ASCII))).isEqualTo(encoded);
			assertThat(new String(Base32.decode(encoded.toLowerCase() + "=="), StandardCharsets.US_ASCII))
				.isEqualTo(text);
		}

		@Test
		@DisplayName("a character outside the alphabet is refused")
		void base32RefusesUnknownCharacters() {
			assertThatThrownBy(() -> Base32.decode("MZ1")).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("a generated secret has 160 bits and round-trips through base32")
		void secretRoundTrips() {
			TotpSecret secret = TotpSecret.generate(new SecureRandom());

			assertThat(secret.bytes()).hasSize(20);
			assertThat(secret.base32()).hasSize(32);
			assertThat(TotpSecret.fromBase32(secret.base32())).isEqualTo(secret);
			assertThat(secret.toString()).doesNotContain(secret.base32());
		}

		@Test
		@DisplayName("the otpauth URI names issuer, account, SHA1, 6 digits and 30 s")
		void otpauthUri() {
			TotpSecret secret = TotpSecret.of(RFC_SEED);

			assertThat(secret.otpauthUri("Nearby Admin", "root@nearby.vn"))
				.isEqualTo("otpauth://totp/Nearby%20Admin:root%40nearby.vn?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
						+ "&issuer=Nearby%20Admin&algorithm=SHA1&digits=6&period=30");
		}

	}

	@Nested
	@DisplayName("TotpSecretCipher")
	class Cipher {

		private final TotpSecretCipher cipher = TotpSecretCipher
			.fromBase64(Base64.getEncoder().encodeToString(new byte[32]));

		@Test
		@DisplayName("FR-AD-01: the seed round-trips and is not stored in clear")
		void roundTrip() {
			TotpSecret secret = TotpSecret.of(RFC_SEED);

			byte[] stored = cipher.encrypt(secret);

			assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("1234567890");
			assertThat(cipher.decrypt(stored)).isEqualTo(secret);
			assertThat(cipher.encrypt(secret)).isNotEqualTo(stored);
		}

		@Test
		@DisplayName("a changed byte or another key fails instead of giving another seed")
		void tamperingFails() {
			byte[] stored = cipher.encrypt(TotpSecret.of(RFC_SEED));
			stored[stored.length - 1] ^= 1;
			TotpSecretCipher otherKey = TotpSecretCipher
				.fromBase64(Base64.getEncoder().encodeToString("another-key-another-key-another!".getBytes()));

			assertThatThrownBy(() -> cipher.decrypt(stored)).isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> otherKey.decrypt(cipher.encrypt(TotpSecret.of(RFC_SEED))))
				.isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> cipher.decrypt(new byte[5])).isInstanceOf(IllegalStateException.class);
		}

		@Test
		@DisplayName("a key that is not base64 of 32 bytes stops the start-up")
		void malformedKeyIsRefused() {
			assertThatThrownBy(() -> TotpSecretCipher.fromBase64("c2hvcnQ=")).isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> TotpSecretCipher.fromBase64("not base64!"))
				.isInstanceOf(IllegalStateException.class);
		}

	}

}

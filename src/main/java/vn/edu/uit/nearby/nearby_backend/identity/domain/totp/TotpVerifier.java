package vn.edu.uit.nearby.nearby_backend.identity.domain.totp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.OptionalLong;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Checks a TOTP code (FR-AD-01, plan R16): the current 30-second step and one step on
 * either side are accepted, for clock drift of the phone; a step at or before the last
 * one accepted for the account is refused, so a code cannot be replayed.
 */
public final class TotpVerifier {

	public static final int ALLOWED_DRIFT_STEPS = 1;

	private static final Pattern SIX_DIGITS = Pattern.compile("\\d{" + TotpGenerator.DIGITS + "}");

	private TotpVerifier() {
	}

	/**
	 * @param lastUsedStep the step of the last accepted code of the account, or null
	 * @return the step the code belongs to, empty when it is wrong, malformed or already
	 * used
	 */
	public static OptionalLong matchingStep(byte[] secret, @Nullable String code, Instant now,
			@Nullable Long lastUsedStep) {
		if (code == null || !SIX_DIGITS.matcher(code).matches()) {
			return OptionalLong.empty();
		}
		long current = TotpGenerator.stepAt(now);
		for (long step = current - ALLOWED_DRIFT_STEPS; step <= current + ALLOWED_DRIFT_STEPS; step++) {
			boolean isUnused = lastUsedStep == null || step > lastUsedStep;
			if (isUnused && sameCode(TotpGenerator.codeAt(secret, step), code)) {
				return OptionalLong.of(step);
			}
		}
		return OptionalLong.empty();
	}

	private static boolean sameCode(String expected, String actual) {
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
				actual.getBytes(StandardCharsets.US_ASCII));
	}

}

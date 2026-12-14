package vn.edu.uit.nearby.nearby_backend.identity.domain.totp;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.time.Instant;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Time-based one-time passwords of RFC 6238 as authenticator apps compute them: HMAC-SHA1
 * over the 30-second time step, dynamic truncation of RFC 4226, 6 digits (FR-AD-01, ADM
 * field rule "TOTP 6 chữ số").
 */
public final class TotpGenerator {

	public static final int DIGITS = 6;

	public static final long STEP_SECONDS = 30;

	private static final String HMAC_SHA1 = "HmacSHA1";

	private static final int MODULUS = 1_000_000;

	private static final int OFFSET_MASK = 0x0F;

	private static final int SIGN_MASK = 0x7F;

	private static final int BYTE_MASK = 0xFF;

	private TotpGenerator() {
	}

	public static long stepAt(Instant time) {
		return Math.floorDiv(time.getEpochSecond(), STEP_SECONDS);
	}

	public static String codeAt(byte[] secret, long step) {
		byte[] hash = hmacSha1(secret, ByteBuffer.allocate(Long.BYTES).putLong(step).array());
		int offset = hash[hash.length - 1] & OFFSET_MASK;
		int binary = ((hash[offset] & SIGN_MASK) << 24) | ((hash[offset + 1] & BYTE_MASK) << 16)
				| ((hash[offset + 2] & BYTE_MASK) << 8) | (hash[offset + 3] & BYTE_MASK);
		return String.format("%0" + DIGITS + "d", binary % MODULUS);
	}

	private static byte[] hmacSha1(byte[] key, byte[] message) {
		try {
			Mac mac = Mac.getInstance(HMAC_SHA1);
			mac.init(new SecretKeySpec(key, HMAC_SHA1));
			return mac.doFinal(message);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("HmacSHA1 is required by every JVM", ex);
		}
	}

}

package vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC signatures of the provider contracts, as lower-case hex.
 */
final class Hmac {

	static final String SHA512 = "HmacSHA512";

	static final String SHA256 = "HmacSHA256";

	private Hmac() {
	}

	static String hex(String algorithm, String secret, byte[] data) {
		try {
			Mac mac = Mac.getInstance(algorithm);
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), algorithm));
			return HexFormat.of().formatHex(mac.doFinal(data));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(algorithm + " is not available", ex);
		}
	}

	static String hex(String algorithm, String secret, String data) {
		return hex(algorithm, secret, data.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Compares in constant time, ignoring hex case, so the timing reveals nothing about
	 * the expected signature.
	 */
	static boolean matches(String expectedHex, String givenHex) {
		if (givenHex == null) {
			return false;
		}
		return MessageDigest.isEqual(expectedHex.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII),
				givenHex.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
	}

}

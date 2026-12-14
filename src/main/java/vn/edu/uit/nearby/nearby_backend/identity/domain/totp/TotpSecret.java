package vn.edu.uit.nearby.nearby_backend.identity.domain.totp;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * The shared seed of an authenticator: 160 random bits, the HMAC-SHA1 key length RFC 4226
 * recommends.
 */
public final class TotpSecret {

	public static final int BYTES = 20;

	private final byte[] value;

	private TotpSecret(byte[] value) {
		if (value.length != BYTES) {
			throw new IllegalArgumentException("A TOTP secret has " + BYTES + " bytes");
		}
		this.value = value.clone();
	}

	public static TotpSecret generate(SecureRandom random) {
		byte[] bytes = new byte[BYTES];
		random.nextBytes(bytes);
		return new TotpSecret(bytes);
	}

	public static TotpSecret of(byte[] bytes) {
		return new TotpSecret(bytes);
	}

	public static TotpSecret fromBase32(String text) {
		return new TotpSecret(Base32.decode(text));
	}

	public byte[] bytes() {
		return value.clone();
	}

	public String base32() {
		return Base32.encode(value);
	}

	/**
	 * The Key URI an authenticator app reads from a QR code
	 * ({@code otpauth://totp/Issuer:account?secret=...&issuer=...}).
	 */
	public String otpauthUri(String issuer, String accountName) {
		String label = encode(issuer) + ":" + encode(accountName);
		return "otpauth://totp/" + label + "?secret=" + base32() + "&issuer=" + encode(issuer)
				+ "&algorithm=SHA1&digits=" + TotpGenerator.DIGITS + "&period=" + TotpGenerator.STEP_SECONDS;
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof TotpSecret secret && Arrays.equals(value, secret.value);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(value);
	}

	@Override
	public String toString() {
		return "TotpSecret[hidden]";
	}

}

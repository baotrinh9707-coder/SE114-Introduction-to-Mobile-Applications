package vn.edu.uit.nearby.nearby_backend.identity.domain.totp;

import java.io.ByteArrayOutputStream;
import java.util.Locale;

/**
 * RFC 4648 base32, the encoding authenticator apps and {@code oathtool -b} expect for a
 * TOTP seed. Encoding leaves out the {@code =} padding; decoding ignores padding, spaces
 * and letter case.
 */
public final class Base32 {

	private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

	private static final int BITS_PER_CHAR = 5;

	private static final int BITS_PER_BYTE = 8;

	private static final int FIVE_BIT_MASK = 0x1F;

	private static final int BYTE_MASK = 0xFF;

	private Base32() {
	}

	public static String encode(byte[] data) {
		StringBuilder text = new StringBuilder((data.length * BITS_PER_BYTE + BITS_PER_CHAR - 1) / BITS_PER_CHAR);
		int buffer = 0;
		int bits = 0;
		for (byte value : data) {
			buffer = (buffer << BITS_PER_BYTE) | (value & BYTE_MASK);
			bits += BITS_PER_BYTE;
			while (bits >= BITS_PER_CHAR) {
				text.append(ALPHABET.charAt((buffer >> (bits - BITS_PER_CHAR)) & FIVE_BIT_MASK));
				bits -= BITS_PER_CHAR;
			}
		}
		if (bits > 0) {
			text.append(ALPHABET.charAt((buffer << (BITS_PER_CHAR - bits)) & FIVE_BIT_MASK));
		}
		return text.toString();
	}

	/**
	 * @throws IllegalArgumentException for a character outside the alphabet
	 */
	public static byte[] decode(String text) {
		String normalized = text.replace("=", "").replace(" ", "").toUpperCase(Locale.ROOT);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		int buffer = 0;
		int bits = 0;
		for (char character : normalized.toCharArray()) {
			int value = ALPHABET.indexOf(character);
			if (value < 0) {
				throw new IllegalArgumentException("Not a base32 character: " + character);
			}
			buffer = (buffer << BITS_PER_CHAR) | value;
			bits += BITS_PER_CHAR;
			if (bits >= BITS_PER_BYTE) {
				bytes.write((buffer >> (bits - BITS_PER_BYTE)) & BYTE_MASK);
				bits -= BITS_PER_BYTE;
			}
		}
		return bytes.toByteArray();
	}

}

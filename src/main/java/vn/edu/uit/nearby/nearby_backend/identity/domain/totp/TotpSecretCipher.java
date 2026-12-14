package vn.edu.uit.nearby.nearby_backend.identity.domain.totp;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM for the TOTP seeds in {@code users.totp_secret_enc} (FR-AD-01, ch4 "seed
 * TOTP mã hoá AES-256-GCM với khoá ngoài CSDL"): a random 96-bit IV is stored in front of
 * the cipher text and its 128-bit tag, so a changed byte or another key fails instead of
 * yielding another seed.
 */
public final class TotpSecretCipher {

	private static final String TRANSFORMATION = "AES/GCM/NoPadding";

	private static final String KEY_NAME = "ADMIN_TOTP_AES_KEY must be base64 of 32 bytes";

	private static final int KEY_BYTES = 32;

	private static final int IV_BYTES = 12;

	private static final int TAG_BITS = 128;

	private final SecretKeySpec key;

	private final SecureRandom random = new SecureRandom();

	public TotpSecretCipher(byte[] keyBytes) {
		Objects.requireNonNull(keyBytes, "keyBytes");
		if (keyBytes.length != KEY_BYTES) {
			throw new IllegalStateException(KEY_NAME);
		}
		this.key = new SecretKeySpec(Arrays.copyOf(keyBytes, KEY_BYTES), "AES");
	}

	/**
	 * @throws IllegalStateException when the text is not base64 of exactly 32 bytes
	 */
	public static TotpSecretCipher fromBase64(String base64Key) {
		try {
			return new TotpSecretCipher(Base64.getDecoder().decode(base64Key.trim()));
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException(KEY_NAME, ex);
		}
	}

	public byte[] encrypt(TotpSecret secret) {
		byte[] iv = new byte[IV_BYTES];
		random.nextBytes(iv);
		byte[] cipherText = run(Cipher.ENCRYPT_MODE, iv, secret.bytes());
		return ByteBuffer.allocate(IV_BYTES + cipherText.length).put(iv).put(cipherText).array();
	}

	/**
	 * @throws IllegalStateException when the bytes were changed or another key encrypted
	 * them
	 */
	public TotpSecret decrypt(byte[] stored) {
		if (stored.length <= IV_BYTES) {
			throw new IllegalStateException("Not an encrypted TOTP secret");
		}
		byte[] iv = Arrays.copyOfRange(stored, 0, IV_BYTES);
		byte[] cipherText = Arrays.copyOfRange(stored, IV_BYTES, stored.length);
		return TotpSecret.of(run(Cipher.DECRYPT_MODE, iv, cipherText));
	}

	private byte[] run(int mode, byte[] iv, byte[] input) {
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
			return cipher.doFinal(input);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("TOTP secret encryption failed", ex);
		}
	}

}

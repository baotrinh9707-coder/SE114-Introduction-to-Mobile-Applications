package vn.edu.uit.nearby.nearby_backend.payment.domain.account;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM for payout account numbers (FR-PM-02, NFR-14, plan PD-4): a random 96-bit
 * IV is stored in front of the cipher text and its 128-bit tag, so a changed byte makes
 * decryption fail instead of returning another number.
 */
public final class AccountNumberCipher {

	private static final String TRANSFORMATION = "AES/GCM/NoPadding";

	private static final int KEY_BYTES = 32;

	private static final int IV_BYTES = 12;

	private static final int TAG_BITS = 128;

	private final SecretKeySpec key;

	private final SecureRandom random = new SecureRandom();

	public AccountNumberCipher(byte[] keyBytes) {
		Objects.requireNonNull(keyBytes, "keyBytes");
		if (keyBytes.length != KEY_BYTES) {
			throw new IllegalStateException("PAYMENT_AES_KEY must be base64 of 32 bytes");
		}
		this.key = new SecretKeySpec(Arrays.copyOf(keyBytes, KEY_BYTES), "AES");
	}

	/**
	 * @throws IllegalStateException when the text is not base64 of exactly 32 bytes
	 */
	public static AccountNumberCipher fromBase64(String base64Key) {
		try {
			return new AccountNumberCipher(Base64.getDecoder().decode(base64Key.trim()));
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("PAYMENT_AES_KEY must be base64 of 32 bytes", ex);
		}
	}

	public byte[] encrypt(AccountNumber number) {
		byte[] iv = new byte[IV_BYTES];
		random.nextBytes(iv);
		byte[] cipherText = run(Cipher.ENCRYPT_MODE, iv, number.digits().getBytes(StandardCharsets.US_ASCII));
		return ByteBuffer.allocate(IV_BYTES + cipherText.length).put(iv).put(cipherText).array();
	}

	/**
	 * @throws IllegalStateException when the bytes were changed or another key encrypted
	 * them
	 */
	public AccountNumber decrypt(byte[] stored) {
		if (stored.length <= IV_BYTES) {
			throw new IllegalStateException("Not an encrypted account number");
		}
		byte[] iv = Arrays.copyOfRange(stored, 0, IV_BYTES);
		byte[] cipherText = Arrays.copyOfRange(stored, IV_BYTES, stored.length);
		return AccountNumber.of(new String(run(Cipher.DECRYPT_MODE, iv, cipherText), StandardCharsets.US_ASCII));
	}

	private byte[] run(int mode, byte[] iv, byte[] input) {
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
			return cipher.doFinal(input);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Account number encryption failed", ex);
		}
	}

}

package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.regex.Pattern;

/**
 * The short code of a payment: the order id sent to the provider (VNPAY
 * {@code vnp_TxnRef}, no special characters) and the VietQR memo {@code HL-<code>}
 * (FR-PM-03, at most 25 characters). Upper-case letters and digits without the look-alike
 * characters 0, O, 1, I and L, so a buyer can type it into a banking app.
 */
public record PaymentCode(String value) {

	public static final int LENGTH = 10;

	public static final String MEMO_PREFIX = "HL-";

	static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

	private static final Pattern SHAPE = Pattern.compile("[" + ALPHABET + "]{" + LENGTH + "}");

	public PaymentCode {
		Objects.requireNonNull(value, "value");
		if (!SHAPE.matcher(value).matches()) {
			throw new IllegalArgumentException("Not a payment code: " + value);
		}
	}

	public static PaymentCode random(RandomGenerator random) {
		StringBuilder code = new StringBuilder(LENGTH);
		for (int i = 0; i < LENGTH; i++) {
			code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		return new PaymentCode(code.toString());
	}

	public String transferMemo() {
		return MEMO_PREFIX + value;
	}

}

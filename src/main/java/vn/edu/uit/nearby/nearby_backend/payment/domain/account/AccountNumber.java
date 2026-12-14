package vn.edu.uit.nearby.nearby_backend.payment.domain.account;

import java.util.Objects;
import java.util.regex.Pattern;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * A bank account number: 6 to 19 digits (field group PAY "số tài khoản số"). It is never
 * shown in clear (FR-PM-02): {@link #toString()} and {@link #masked()} keep only the last
 * four digits, so a log line cannot leak it by accident.
 */
public final class AccountNumber {

	private static final Pattern DIGITS = Pattern.compile("\\d{6,19}");

	private static final String MASK = "•••• ";

	private final String digits;

	private AccountNumber(String digits) {
		this.digits = digits;
	}

	/**
	 * Spaces and dashes the user typed are dropped.
	 * @throws InvalidRequestException {@code INVALID_ACCOUNT_NUMBER}
	 */
	public static AccountNumber of(String raw) {
		Objects.requireNonNull(raw, "raw");
		String cleaned = raw.replaceAll("[\\s-]", "");
		if (!DIGITS.matcher(cleaned).matches()) {
			throw new InvalidRequestException(ErrorCodes.INVALID_ACCOUNT_NUMBER,
					"An account number has 6 to 19 digits.");
		}
		return new AccountNumber(cleaned);
	}

	public String digits() {
		return digits;
	}

	public String last4() {
		return digits.substring(digits.length() - 4);
	}

	public String masked() {
		return mask(last4());
	}

	public static String mask(String last4) {
		return MASK + last4;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof AccountNumber number && number.digits.equals(digits);
	}

	@Override
	public int hashCode() {
		return digits.hashCode();
	}

	@Override
	public String toString() {
		return masked();
	}

}

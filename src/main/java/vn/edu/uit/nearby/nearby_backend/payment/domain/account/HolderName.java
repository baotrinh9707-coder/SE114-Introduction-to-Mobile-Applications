package vn.edu.uit.nearby.nearby_backend.payment.domain.account;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * The account holder's name as banks and VietQR write it: upper case, no accents
 * ({@code account_holder_name}). "Nguyễn Văn Đức" becomes "NGUYEN VAN DUC".
 */
public record HolderName(String value) {

	public static final String FIELD = "accountHolderName";

	private static final int MAX_LENGTH = 100;

	private static final Pattern SHAPE = Pattern.compile("[A-Z]+( [A-Z]+)*");

	private static final Pattern MARKS = Pattern.compile("\\p{M}+");

	public HolderName {
		Objects.requireNonNull(value, "value");
		if (value.length() > MAX_LENGTH || !SHAPE.matcher(value).matches()) {
			throw InvalidRequestException.invalidField(FIELD,
					"Use the name printed on the account, letters and spaces only.");
		}
	}

	/**
	 * @throws InvalidRequestException {@code VALIDATION_FAILED} on
	 * {@code accountHolderName}
	 */
	public static HolderName of(String raw) {
		Objects.requireNonNull(raw, "raw");
		String withoutD = raw.replace('đ', 'd').replace('Đ', 'D');
		String withoutMarks = MARKS.matcher(Normalizer.normalize(withoutD, Normalizer.Form.NFD)).replaceAll("");
		return new HolderName(withoutMarks.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT));
	}

}

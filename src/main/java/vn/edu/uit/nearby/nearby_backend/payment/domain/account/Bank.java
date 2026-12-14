package vn.edu.uit.nearby.nearby_backend.payment.domain.account;

import java.util.Objects;

/**
 * A NAPAS member bank (plan PD-6): the BIN is the VietQR acquirer id.
 *
 * @param code the short code, such as {@code VCB}
 * @param shortName the name shown on screens and stored in {@code bank_name}
 */
public record Bank(String bin, String code, String shortName, String name) {

	public Bank {
		Objects.requireNonNull(bin, "bin");
		Objects.requireNonNull(code, "code");
		Objects.requireNonNull(shortName, "shortName");
		Objects.requireNonNull(name, "name");
		if (!bin.matches("\\d{6,8}")) {
			throw new IllegalArgumentException("A bank BIN has 6 to 8 digits: " + bin);
		}
	}

}

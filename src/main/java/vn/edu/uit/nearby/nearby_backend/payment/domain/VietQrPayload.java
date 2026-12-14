package vn.edu.uit.nearby.nearby_backend.payment.domain;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;

/**
 * A dynamic NAPAS VietQR string (EMVCo merchant-presented QR, FR-PM-03), built locally
 * without calling anyone: a transfer to the seller's account of the exact amount with the
 * memo {@code HL-<code>}. Each field is ID, two-digit length, value; field 63 is the
 * CRC-16/CCITT-FALSE (polynomial 0x1021, initial 0xFFFF) of everything before it
 * including "6304".
 */
public final class VietQrPayload {

	private static final String NAPAS_GUID = "A000000727";

	private static final String TRANSFER_TO_ACCOUNT = "QRIBFTTA";

	private static final String VND = "704";

	private static final String VIETNAM = "VN";

	private static final int MAX_FIELD_LENGTH = 99;

	private VietQrPayload() {
	}

	public static String of(String bankBin, String accountNumber, long amountVnd, String memo) {
		Objects.requireNonNull(bankBin, "bankBin");
		Objects.requireNonNull(accountNumber, "accountNumber");
		Objects.requireNonNull(memo, "memo");
		if (amountVnd <= 0) {
			throw new IllegalArgumentException("A VietQR amount is positive");
		}
		String beneficiary = field("00", bankBin) + field("01", accountNumber);
		String merchantAccount = field("00", NAPAS_GUID) + field("01", beneficiary) + field("02", TRANSFER_TO_ACCOUNT);
		String body = field("00", "01") + field("01", "12") + field("38", merchantAccount) + field("53", VND)
				+ field("54", Long.toString(amountVnd)) + field("58", VIETNAM) + field("62", field("08", memo))
				+ "6304";
		return body + crc16(body);
	}

	static String crc16(String data) {
		int crc = 0xFFFF;
		for (byte b : data.getBytes(StandardCharsets.UTF_8)) {
			crc ^= (b & 0xFF) << 8;
			for (int bit = 0; bit < 8; bit++) {
				crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
				crc &= 0xFFFF;
			}
		}
		return String.format(Locale.ROOT, "%04X", crc);
	}

	private static String field(String id, String value) {
		if (value.isEmpty() || value.length() > MAX_FIELD_LENGTH) {
			throw new IllegalArgumentException("An EMVCo field holds 1 to 99 characters");
		}
		return id + String.format(Locale.ROOT, "%02d", value.length()) + value;
	}

}

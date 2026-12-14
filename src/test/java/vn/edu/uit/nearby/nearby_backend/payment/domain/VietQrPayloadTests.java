package vn.edu.uit.nearby.nearby_backend.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("VietQrPayload (FR-PM-03, NAPAS/EMVCo)")
class VietQrPayloadTests {

	@Test
	@DisplayName("CRC-16/CCITT-FALSE of the published check string \"123456789\" is 29B1")
	void crcReferenceValue() {
		assertThat(VietQrPayload.crc16("123456789")).isEqualTo("29B1");
	}

	@Test
	@DisplayName("a dynamic QR to a Vietcombank account of 500 000 VND with the memo HL-<code>")
	void fullPayload() {
		String payload = VietQrPayload.of("970436", "0123456789", 500_000, "HL-ABCDEFGH23");

		assertThat(payload).isEqualTo("000201" + "010212" + "3854" + "0010A000000727" + "0124" + "0006970436"
				+ "01100123456789" + "0208QRIBFTTA" + "5303704" + "5406500000" + "5802VN" + "6217" + "0813HL-ABCDEFGH23"
				+ "6304" + payload.substring(payload.length() - 4));
		assertThat(payload.substring(payload.length() - 4))
			.isEqualTo(VietQrPayload.crc16(payload.substring(0, payload.length() - 4)));
		assertThat(payload.length()).isLessThanOrEqualTo(512);
	}

	@Test
	@DisplayName("the amount, the account and the memo are in the payload")
	void containsTheTransferFields() {
		String payload = VietQrPayload.of("970415", "123456", 10_000, "HL-ZZZZZZZZZZ");

		assertThat(payload).contains("540510000").contains("0106123456").contains("0813HL-ZZZZZZZZZZ");
	}

	@Test
	@DisplayName("a zero amount or an empty field is refused")
	void invalidInput() {
		assertThatThrownBy(() -> VietQrPayload.of("970436", "0123456789", 0, "HL-A"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> VietQrPayload.of("970436", "", 1000, "HL-A"))
			.isInstanceOf(IllegalArgumentException.class);
	}

}

package vn.edu.uit.nearby.nearby_backend.payment.web;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.payment.application.VietQrService.IssuedQr;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Bank;

/**
 * Request and response bodies of the payment API (field group PAY).
 */
public final class PaymentRequests {

	private PaymentRequests() {
	}

	@Schema(description = "UC-PM-01: the method and the transaction version the buyer saw (optimistic lock)")
	public record ChoosePaymentMethodRequest(@NotNull PaymentMethod method, @NotNull @PositiveOrZero Long version) {

	}

	/**
	 * The number and the password are never logged: {@link #toString()} leaves them out.
	 */
	@Schema(description = "UC-PM-02 (A24): a NAPAS bank BIN from GET /banks, the account number (6-19 digits, "
			+ "spaces allowed), the holder name (accents are removed, upper case) and the account password")
	public record SavePayoutAccountRequest(@NotBlank @Size(max = 8) String bankBin,
			@NotBlank @Size(max = 40) String accountNumber, @NotBlank @Size(max = 100) String accountHolderName,
			@NotBlank @Size(max = 128) String password) {

		@Override
		public String toString() {
			return "SavePayoutAccountRequest[bankBin=" + bankBin + "]";
		}

	}

	@Schema(description = "W08: why the bank refused the payout")
	public record MarkPayoutFailedRequest(@NotBlank @Size(max = 200) String reason) {

	}

	@Schema(description = "UC-PM-03 (A23): render qrPayload as a QR code; the buyer's banking app fills the account, "
			+ "the amount and the memo")
	public record VietQrIssuedResponse(UUID paymentId,
			@Schema(description = "EMVCo/NAPAS VietQR string") String qrPayload,
			@Schema(example = "HL-ABCDEFGH23") String memo, long amount, String bankName, String bankBin,
			@Schema(example = "•••• 6789") String maskedAccountNumber, String accountHolderName) {

		static VietQrIssuedResponse of(IssuedQr issued) {
			Payment payment = issued.payment();
			return new VietQrIssuedResponse(payment.getId(), payment.getQrPayload(), payment.getTransferMemo(),
					payment.getAmount(), issued.account().getBankName(), issued.account().getBankBin(),
					issued.account().maskedNumber(), issued.account().getAccountHolderName());
		}

	}

	@Schema(description = "UC-PM-05 (A23): open paymentUrl in a browser or web view before expiresAt; the result "
			+ "arrives by notification or GET /payments/{paymentId}")
	public record SafePaymentStartedResponse(UUID paymentId, String provider, String paymentUrl, long amount, long fee,
			long total, Instant expiresAt) {

		static SafePaymentStartedResponse of(Payment payment) {
			return new SafePaymentStartedResponse(payment.getId(), payment.getProvider(), payment.getPaymentUrl(),
					payment.getAmount(), payment.getFee(), payment.totalAmount(), payment.getExpiresAt());
		}

	}

	@Schema(description = "A NAPAS bank for the A24 picker")
	public record BankResponse(String bin, String code, String shortName, String name) {

		static BankResponse of(Bank bank) {
			return new BankResponse(bank.bin(), bank.code(), bank.shortName(), bank.name());
		}

	}

}

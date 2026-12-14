package vn.edu.uit.nearby.nearby_backend.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import vn.edu.uit.nearby.nearby_backend.payment.PaymentTestSupport;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentMethodService.PaymentOption;
import vn.edu.uit.nearby.nearby_backend.payment.application.PaymentMethodService.PaymentOptions;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * UC-PM-01, UC-PM-03/04 and UC-PM-05 through the services against PostgreSQL: the method
 * options and choice (FR-PM-01, FR-PM-12), VietQR (FR-PM-03) and the start of a Safe
 * Payment (FR-PM-04).
 */
@IntegrationTest
class PaymentFlowIntegrationTests extends PaymentTestSupport {

	@Autowired
	PaymentMethodService methods;

	@Autowired
	VietQrService vietQr;

	@Autowired
	SafePaymentService safePayments;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	@Nested
	@DisplayName("UC-PM-01 options and choice (FR-PM-01, FR-PM-12)")
	class Methods {

		@Test
		@DisplayName("price 500 000: CASH on, VietQR off without a payout account, Safe Payment 10 000 + 510 000 "
				+ "through SANDBOX; CASH is the default")
		void options() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);

			PaymentOptions options = methods.options(buyer, transaction);

			assertThat(options.chosenMethod()).isEqualTo(PaymentMethod.CASH);
			assertThat(options.options()).containsExactly(
					new PaymentOption(PaymentMethod.CASH, true, null, PRICE, 0, PRICE, null),
					new PaymentOption(PaymentMethod.BANK_TRANSFER_QR, false, "SELLER_HAS_NO_PAYOUT_ACCOUNT", PRICE, 0,
							PRICE, null),
					new PaymentOption(PaymentMethod.SAFE_PAYMENT, true, null, PRICE, 10_000, 510_000, "SANDBOX"));
		}

		@Test
		@DisplayName("BR-09: a free item offers no method")
		void freeItem() {
			UUID transaction = acceptedTransaction(buyer, seller, 0);

			assertThat(methods.options(seller, transaction).options()).allSatisfy(option -> {
				assertThat(option.enabled()).isFalse();
				assertThat(option.disabledReason()).isEqualTo("FREE_ITEM");
			});
			assertCode(() -> methods.choose(buyer, transaction, PaymentMethod.CASH, 0), "PAYMENT_METHOD_UNAVAILABLE");
		}

		@Test
		@DisplayName("FR-PM-12: Safe Payment off for 9 999; choosing it anyway is 422 SAFE_PAYMENT_LIMIT")
		void outsideLimits() {
			UUID transaction = acceptedTransaction(buyer, seller, 9_999);

			assertThat(methods.options(buyer, transaction).options().get(2).disabledReason())
				.isEqualTo("OUTSIDE_SAFE_PAYMENT_LIMITS");
			assertCode(() -> methods.choose(buyer, transaction, PaymentMethod.SAFE_PAYMENT, 0), "SAFE_PAYMENT_LIMIT");
		}

		@Test
		@DisplayName("the buyer chooses with the version; the transaction stores the method and a new version")
		void choose() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);

			PaymentOptions options = methods.choose(buyer, transaction, PaymentMethod.SAFE_PAYMENT, 0);

			assertThat(options.chosenMethod()).isEqualTo(PaymentMethod.SAFE_PAYMENT);
			assertThat(options.transactionVersion()).isEqualTo(transactionVersion(transaction)).isPositive();
		}

		@Test
		@DisplayName("a stale version is 409 VERSION_CONFLICT; the seller 403; a stranger 404; OFFERED 409")
		void guards() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			UUID offered = transaction(buyer, seller, PRICE, "OFFERED", "CASH");

			assertCode(() -> methods.choose(buyer, transaction, PaymentMethod.SAFE_PAYMENT, 7), "VERSION_CONFLICT");
			assertCode(() -> methods.choose(seller, transaction, PaymentMethod.CASH, 0), "ACCESS_DENIED");
			assertCode(() -> methods.choose(UUID.randomUUID(), transaction, PaymentMethod.CASH, 0),
					"TRANSACTION_NOT_FOUND");
			assertCode(() -> methods.options(UUID.randomUUID(), transaction), "TRANSACTION_NOT_FOUND");
			assertCode(() -> methods.choose(buyer, offered, PaymentMethod.CASH, 0), "TRANSACTION_NOT_ACCEPTED");
		}

		@Test
		@DisplayName("VietQR without the seller's payout account is 409 PAYMENT_METHOD_UNAVAILABLE")
		void qrNeedsAccount() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);

			assertCode(() -> methods.choose(buyer, transaction, PaymentMethod.BANK_TRANSFER_QR, 0),
					"PAYMENT_METHOD_UNAVAILABLE");
		}

		@Test
		@DisplayName("FR-PM-01 acceptance: changing the method voids the issued QR")
		void changeVoidsQr() {
			payoutAccount(seller, Duration.ZERO);
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			methods.choose(buyer, transaction, PaymentMethod.BANK_TRANSFER_QR, 0);
			Payment qr = vietQr.issue(buyer, transaction).payment();

			methods.choose(buyer, transaction, PaymentMethod.CASH, transactionVersion(transaction));

			assertThat(paymentStatus(qr.getId())).isEqualTo("VOIDED");
			assertThat(transactionPaymentStatus(transaction)).isEqualTo("VOIDED");
		}

		@Test
		@DisplayName("FR-PM-01: a change after a Safe Payment started is 409 PAYMENT_ALREADY_INITIATED")
		void noChangeAfterSafeStarted() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			methods.choose(buyer, transaction, PaymentMethod.SAFE_PAYMENT, 0);
			safePayments.start(buyer, transaction, "127.0.0.1");

			assertCode(() -> methods.choose(buyer, transaction, PaymentMethod.CASH, transactionVersion(transaction)),
					"PAYMENT_ALREADY_INITIATED");
			assertThat(methods.options(buyer, transaction).methodLocked()).isTrue();
		}

	}

	@Nested
	@DisplayName("UC-PM-03/04 VietQR (FR-PM-03)")
	class VietQr {

		@Test
		@DisplayName("QR_ISSUED with the seller's account, the amount and HL-<code> in the EMVCo payload; no journal")
		void issue() {
			PayoutAccount account = payoutAccount(seller, Duration.ofHours(24));
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "BANK_TRANSFER_QR");

			VietQrService.IssuedQr issued = vietQr.issue(buyer, transaction);

			Payment qr = issued.payment();
			assertThat(qr.getQrPayload()).startsWith("000201010212")
				.contains("0006970436", "0110" + ACCOUNT_NUMBER, "5406500000", qr.getTransferMemo());
			assertThat(qr.getTransferMemo()).startsWith("HL-").hasSize(13);
			assertThat(issued.account().getId()).isEqualTo(account.getId());
			assertThat(paymentStatus(qr.getId())).isEqualTo("QR_ISSUED");
			assertThat(transactionPaymentStatus(transaction)).isEqualTo("QR_ISSUED");
			assertThat(journals(qr.getId(), "CAPTURE")).isZero();
		}

		@Test
		@DisplayName("a second QR while one is issued is 409 PAYMENT_ALREADY_INITIATED; the method must be VietQR")
		void guards() {
			payoutAccount(seller, Duration.ZERO);
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);

			assertCode(() -> vietQr.issue(buyer, transaction), "PAYMENT_METHOD_UNAVAILABLE");
			chooseMethod(transaction, "BANK_TRANSFER_QR");
			vietQr.issue(buyer, transaction);
			assertCode(() -> vietQr.issue(buyer, transaction), "PAYMENT_ALREADY_INITIATED");
		}

		@Test
		@DisplayName("UC-PM-04: the seller confirms -> CONFIRMED_BY_SELLER; the buyer 403; a stranger 404")
		void confirm() {
			payoutAccount(seller, Duration.ZERO);
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "BANK_TRANSFER_QR");
			UUID qr = vietQr.issue(buyer, transaction).payment().getId();

			assertCode(() -> vietQr.confirmReceived(buyer, qr), "ACCESS_DENIED");
			assertCode(() -> vietQr.confirmReceived(UUID.randomUUID(), qr), "PAYMENT_NOT_FOUND");
			vietQr.confirmReceived(seller, qr);

			assertThat(paymentStatus(qr)).isEqualTo("CONFIRMED_BY_SELLER");
			assertThat(transactionPaymentStatus(transaction)).isEqualTo("CONFIRMED_BY_SELLER");
			assertCode(() -> vietQr.confirmReceived(seller, qr), "PAYMENT_STATUS_CONFLICT");
		}

	}

	@Nested
	@DisplayName("UC-PM-05 start (FR-PM-04)")
	class Safe {

		@Test
		@DisplayName("FR-PM-04 acceptance: price 500 000 -> PENDING order of 510 000 for 15 minutes with the "
				+ "provider's URL")
		void start() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "SAFE_PAYMENT");

			Payment payment = safePayments.start(buyer, transaction, "127.0.0.1");

			assertThat(payment.totalAmount()).isEqualTo(510_000);
			assertThat(payment.getFee()).isEqualTo(10_000);
			assertThat(payment.getProvider()).isEqualTo("SANDBOX");
			assertThat(payment.getPaymentUrl()).contains("order=" + payment.getGatewayOrderId(), "amount=510000");
			assertThat(Duration.between(payment.getCreatedAt(), payment.getExpiresAt()))
				.isEqualTo(Duration.ofMinutes(15));
			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
			assertThat(transactionPaymentStatus(transaction)).isEqualTo("PENDING");
			assertThat(journals(payment.getId(), "CAPTURE")).isZero();
		}

		@Test
		@DisplayName("UC-PM-05 E2: a second start while PENDING is 409 PAYMENT_ALREADY_INITIATED")
		void onlyOne() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "SAFE_PAYMENT");
			safePayments.start(buyer, transaction, "127.0.0.1");

			assertCode(() -> safePayments.start(buyer, transaction, "127.0.0.1"), "PAYMENT_ALREADY_INITIATED");
		}

		@Test
		@DisplayName("UC-PM-05 E1 and E3: 422 SAFE_PAYMENT_LIMIT; provider down 503 GATEWAY_UNAVAILABLE and nothing kept")
		void errors() {
			UUID cheap = acceptedTransaction(buyer, seller, 9_999);
			chooseMethod(cheap, "SAFE_PAYMENT");
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);
			chooseMethod(transaction, "SAFE_PAYMENT");
			sandbox.setUnavailable(true);

			assertCode(() -> safePayments.start(buyer, cheap, "127.0.0.1"), "SAFE_PAYMENT_LIMIT");
			assertCode(() -> safePayments.start(buyer, transaction, "127.0.0.1"), "GATEWAY_UNAVAILABLE");
			assertThat(jdbc.sql("SELECT count(*) FROM payments WHERE transaction_id = :tx")
				.param("tx", transaction)
				.query(Long.class)
				.single()).isZero();
		}

		@Test
		@DisplayName("the method must be SAFE_PAYMENT first (409 PAYMENT_METHOD_UNAVAILABLE)")
		void methodFirst() {
			UUID transaction = acceptedTransaction(buyer, seller, PRICE);

			assertCode(() -> safePayments.start(buyer, transaction, "127.0.0.1"), "PAYMENT_METHOD_UNAVAILABLE");
		}

	}

	static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class)
			.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(code));
	}

	static Instant later(Payment payment, Duration after) {
		return payment.getCreatedAt().plus(after);
	}

}

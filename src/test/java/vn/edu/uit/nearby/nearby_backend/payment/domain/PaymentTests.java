package vn.edu.uit.nearby.nearby_backend.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.FEE;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.PRICE;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.heldSafe;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.issuedQr;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.pendingSafe;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment.ReleaseCondition;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;

class PaymentTests {

	@Nested
	@DisplayName("VietQR (FR-PM-03, UC-PM-03/04)")
	class VietQr {

		@Test
		@DisplayName("a new QR is QR_ISSUED with no fee, the memo HL-<code> and the seller's account")
		void issued() {
			Payment qr = issuedQr();

			assertThat(qr.getStatus()).isEqualTo(PaymentStatus.QR_ISSUED);
			assertThat(qr.getMethod()).isEqualTo(PaymentMethod.BANK_TRANSFER_QR);
			assertThat(qr.getFee()).isZero();
			assertThat(qr.totalAmount()).isEqualTo(PRICE);
			assertThat(qr.getTransferMemo()).isEqualTo("HL-ABCDEFGH23");
			assertThat(qr.getPayoutAccountId()).isNotNull();
			assertThat(qr.getStatus().isLive()).isTrue();
		}

		@Test
		@DisplayName("UC-PM-04: the seller confirms -> CONFIRMED_BY_SELLER with the time")
		void sellerConfirms() {
			Payment qr = issuedQr();

			qr.confirmReceivedBy(qr.getPayeeId(), NOW.plusSeconds(10));

			assertThat(qr.getStatus()).isEqualTo(PaymentStatus.CONFIRMED_BY_SELLER);
			assertThat(qr.getConfirmedAt()).isEqualTo(NOW.plusSeconds(10));
		}

		@Test
		@DisplayName("the buyer cannot confirm the transfer for the seller")
		void buyerCannotConfirm() {
			Payment qr = issuedQr();

			assertThatThrownBy(() -> qr.confirmReceivedBy(qr.getPayerId(), NOW))
				.isInstanceOf(OperationNotAllowedException.class);
		}

		@Test
		@DisplayName("FR-PM-01: a method change or the end of the transaction voids the QR; a void QR cannot be "
				+ "confirmed")
		void voided() {
			Payment qr = issuedQr();

			qr.voidQr(NOW);

			assertThat(qr.getStatus()).isEqualTo(PaymentStatus.VOIDED);
			assertCode(() -> qr.confirmReceivedBy(qr.getPayeeId(), NOW), "PAYMENT_STATUS_CONFLICT");
		}

	}

	@Nested
	@DisplayName("Safe Payment (FR-PM-04, UC-PM-05)")
	class Safe {

		@Test
		@DisplayName("PENDING for 15 minutes: expires_at = created_at + payment.link_ttl_minutes")
		void pendingWithLink() {
			Payment payment = pendingSafe();

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
			assertThat(payment.totalAmount()).isEqualTo(510_000);
			assertThat(payment.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
			assertThat(payment.getGatewayOrderId()).isEqualTo("ABCDEFGH23");
			assertThat(payment.getProvider()).isEqualTo("SANDBOX");
		}

		@Test
		@DisplayName("the link is expired at 15 minutes, not one millisecond before")
		void linkExpiry() {
			Payment payment = pendingSafe();

			assertThat(payment.isLinkExpired(NOW.plus(Duration.ofMinutes(15)).minusMillis(1))).isFalse();
			assertThat(payment.isLinkExpired(NOW.plus(Duration.ofMinutes(15)))).isTrue();
		}

		@Test
		@DisplayName("the payment URL is attached while PENDING")
		void paymentUrl() {
			Payment payment = pendingSafe();

			payment.attachPaymentUrl("https://pay.example/1", NOW);

			assertThat(payment.getPaymentUrl()).isEqualTo("https://pay.example/1");
		}

		@Test
		@DisplayName("PENDING -> SUCCEEDED_HELD keeps the provider transaction id and the time")
		void succeeds() {
			Payment payment = pendingSafe();

			payment.succeed("VNP-777", NOW.plusSeconds(30));

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED_HELD);
			assertThat(payment.getGatewayTxnId()).isEqualTo("VNP-777");
			assertThat(payment.getSucceededAt()).isEqualTo(NOW.plusSeconds(30));
		}

		@Test
		@DisplayName("a second success changes nothing: 409 PAYMENT_STATUS_CONFLICT")
		void succeedsOnce() {
			Payment payment = heldSafe();

			assertCode(() -> payment.succeed("VNP-2", NOW), "PAYMENT_STATUS_CONFLICT");
			assertThat(payment.getGatewayTxnId()).isEqualTo("GW-1");
		}

		@Test
		@DisplayName("PENDING -> FAILED with the gateway's reason (UC-PM-05 E4)")
		void fails() {
			Payment payment = pendingSafe();

			payment.fail("24", NOW);

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
			assertThat(payment.getFailureCode()).isEqualTo("24");
		}

		@Test
		@DisplayName("PENDING -> EXPIRED (UC-PM-05 E5)")
		void expires() {
			Payment payment = pendingSafe();

			payment.expire(null, NOW);

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.EXPIRED);
			assertThat(payment.isLinkExpired(NOW)).isFalse();
		}

		@Test
		@DisplayName("a success after EXPIRED or FAILED is recorded as a late capture; the state stays (PD-11)")
		void lateCapture() {
			Payment payment = pendingSafe();
			payment.expire(Payment.CANCELLED_WITH_TRANSACTION, NOW);

			assertThat(payment.isLateSuccessCandidate()).isTrue();
			payment.recordLateCapture("VNP-LATE", NOW.plusSeconds(1));

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.EXPIRED);
			assertThat(payment.getGatewayTxnId()).isEqualTo("VNP-LATE");
			assertThat(payment.isLateSuccessCandidate()).isFalse();
			assertCode(() -> payment.recordLateCapture("VNP-LATE-2", NOW), "PAYMENT_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("a live payment is not a late success")
		void liveIsNotLate() {
			assertCode(() -> pendingSafe().recordLateCapture("X", NOW), "PAYMENT_STATUS_CONFLICT");
		}

	}

	@Nested
	@DisplayName("release (FR-PM-07, FR-PM-09, BR-11)")
	class Release {

		@Test
		@DisplayName("COMPLETED and no dispute: RELEASED")
		void released() {
			Payment payment = heldSafe();

			assertThat(payment.release(new ReleaseCondition(true, false), NOW)).isTrue();

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.RELEASED);
			assertThat(payment.getReleasedAt()).isEqualTo(NOW);
		}

		@Test
		@DisplayName("an open dispute holds the release")
		void disputeHolds() {
			Payment payment = heldSafe();

			assertThat(payment.release(new ReleaseCondition(true, true), NOW)).isFalse();

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED_HELD);
		}

		@Test
		@DisplayName("not completed: no release")
		void notCompleted() {
			assertThat(heldSafe().release(new ReleaseCondition(false, false), NOW)).isFalse();
		}

		@Test
		@DisplayName("only a held payment is released")
		void onlyHeld() {
			assertCode(() -> pendingSafe().release(new ReleaseCondition(true, false), NOW), "PAYMENT_STATUS_CONFLICT");
		}

	}

	@Nested
	@DisplayName("refund (FR-PM-08)")
	class Refunds {

		@Test
		@DisplayName("SUCCEEDED_HELD -> REFUND_PENDING -> REFUNDED with the time")
		void refunded() {
			Payment payment = heldSafe();

			payment.startRefund(NOW);
			payment.refundSettled(NOW.plusSeconds(5));

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
			assertThat(payment.getRefundedAt()).isEqualTo(NOW.plusSeconds(5));
		}

		@Test
		@DisplayName("out of attempts: REFUND_FAILED; Finance retries -> REFUND_PENDING")
		void gaveUpThenRetried() {
			Payment payment = heldSafe();
			payment.startRefund(NOW);

			payment.refundGaveUp(NOW);
			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUND_FAILED);
			payment.retryRefund(NOW);

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
		}

		@Test
		@DisplayName("a refund after the release is 409 PAYMENT_ALREADY_RELEASED (FR-MD-07)")
		void afterRelease() {
			Payment payment = heldSafe();
			payment.release(new ReleaseCondition(true, false), NOW);

			assertCode(() -> payment.startRefund(NOW), "PAYMENT_ALREADY_RELEASED");
		}

		@Test
		@DisplayName("a late capture keeps its state when the refund settles or gives up")
		void lateCaptureRefund() {
			Payment payment = pendingSafe();
			payment.expire(null, NOW);
			payment.recordLateCapture("VNP-L", NOW);

			payment.refundGaveUp(NOW);
			payment.retryRefund(NOW);
			payment.refundSettled(NOW.plusSeconds(1));

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.EXPIRED);
			assertThat(payment.getRefundedAt()).isEqualTo(NOW.plusSeconds(1));
		}

	}

	@Test
	@DisplayName("a status query records its time")
	void statusQuery() {
		Payment payment = pendingSafe();

		payment.recordStatusQuery(NOW.plusSeconds(300));

		assertThat(payment.getLastStatusQueryAt()).isEqualTo(NOW.plusSeconds(300));
	}

	@Test
	@DisplayName("both parties, and nobody else, are parties of the payment")
	void parties() {
		Payment payment = pendingSafe();

		assertThat(payment.isParty(payment.getPayerId())).isTrue();
		assertThat(payment.isParty(payment.getPayeeId())).isTrue();
		assertThat(payment.isParty(UUID.randomUUID())).isFalse();
	}

	@Test
	@DisplayName("an amount of 0 is refused (BR-09: a free item has no payment)")
	void positiveAmount() {
		assertThatThrownBy(() -> Payment.startSafe(new Payment.SafeStart(UUID.randomUUID(), UUID.randomUUID(),
				UUID.randomUUID(), 0, FEE, "SANDBOX", PaymentFixtures.CODE, Duration.ofMinutes(15)), NOW))
			.isInstanceOf(IllegalArgumentException.class);
	}

	static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class)
			.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(code));
	}

	@Test
	void conflictIsAConflictException() {
		assertThatThrownBy(() -> heldSafe().succeed("x", NOW)).isInstanceOf(ConflictException.class);
	}

}

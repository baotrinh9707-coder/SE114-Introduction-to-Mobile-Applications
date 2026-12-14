package vn.edu.uit.nearby.nearby_backend.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentFixtures.heldSafe;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentTests.assertCode;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumber;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumberCipher;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Bank;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.HolderName;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;

class PayoutAndRefundTests {

	private static final AccountNumberCipher CIPHER = new AccountNumberCipher(new byte[32]);

	private static PayoutAccount account(UUID seller, Duration lock) {
		return PayoutAccount.open(seller, new Bank("970436", "VCB", "Vietcombank", "Vietcombank"),
				AccountNumber.of("0123456789"), HolderName.of("Nguyen Van A"), CIPHER, lock, NOW);
	}

	@Nested
	@DisplayName("Payout (tab:sm-payout, FR-PM-07)")
	class Payouts {

		private final UUID seller = UUID.randomUUID();

		@Test
		@DisplayName("created PENDING, MANUAL_BATCH, scheduled at the later of now and the lock end")
		void created() {
			Payout payout = Payout.forRelease(UUID.randomUUID(), seller, 500_000, NOW.plusSeconds(3600), NOW);

			assertThat(payout.getStatus()).isEqualTo(PayoutStatus.PENDING);
			assertThat(payout.getChannel()).isEqualTo("MANUAL_BATCH");
			assertThat(payout.getScheduledAt()).isEqualTo(NOW.plusSeconds(3600));
			assertThat(Payout.forRelease(UUID.randomUUID(), seller, 1, NOW.minusSeconds(5), NOW).getScheduledAt())
				.isEqualTo(NOW);
		}

		@Test
		@DisplayName("FR-PM-02 acceptance: a payout within 24 h of an account change stays PENDING until the lock ends")
		void waitsForTheLock() {
			Payout payout = Payout.forRelease(UUID.randomUUID(), seller, 500_000, NOW, NOW);
			PayoutAccount changed = account(seller, Duration.ofHours(24));

			assertThat(payout.isReadyForBatch(changed, NOW.plus(Duration.ofHours(23)))).isFalse();
			assertCode(() -> payout.addToBatch("B1", changed, NOW.plus(Duration.ofHours(23))),
					"PAYMENT_STATUS_CONFLICT");
			assertThat(payout.isReadyForBatch(changed, NOW.plus(Duration.ofHours(24)))).isTrue();
		}

		@Test
		@DisplayName("FR-PM-07: no payout account -> stays PENDING")
		void waitsForAnAccount() {
			Payout payout = Payout.forRelease(UUID.randomUUID(), seller, 500_000, NOW, NOW);

			assertThat(payout.isReadyForBatch(null, NOW.plusSeconds(60))).isFalse();
		}

		@Test
		@DisplayName("PENDING -> PROCESSING (batch, account) -> PAID with who and when")
		void paid() {
			Payout payout = Payout.forRelease(UUID.randomUUID(), seller, 500_000, NOW, NOW);
			PayoutAccount account = account(seller, Duration.ZERO);
			UUID finance = UUID.randomUUID();

			payout.addToBatch("PB-1", account, NOW);
			payout.markPaid(finance, NOW.plusSeconds(10));

			assertThat(payout.getStatus()).isEqualTo(PayoutStatus.PAID);
			assertThat(payout.getBatchRef()).isEqualTo("PB-1");
			assertThat(payout.getBatchedAt()).as("BG-3: when it joined the batch").isEqualTo(NOW);
			assertThat(payout.getPayoutAccountId()).isEqualTo(account.getId());
			assertThat(payout.getMarkedPaidBy()).isEqualTo(finance);
			assertThat(payout.getPaidAt()).isEqualTo(NOW.plusSeconds(10));
			assertThat(payout.getAttemptCount()).isEqualTo((short) 1);
		}

		@Test
		@DisplayName("PROCESSING -> FAILED -> PENDING again without batch or account")
		void failedThenRetried() {
			Payout payout = Payout.forRelease(UUID.randomUUID(), seller, 500_000, NOW, NOW);
			payout.addToBatch("PB-1", account(seller, Duration.ZERO), NOW);

			payout.markFailed("account closed", NOW);
			assertThat(payout.getStatus()).isEqualTo(PayoutStatus.FAILED);
			payout.retry(NOW);

			assertThat(payout.getStatus()).isEqualTo(PayoutStatus.PENDING);
			assertThat(payout.getBatchRef()).isNull();
			assertThat(payout.getBatchedAt()).isNull();
			assertThat(payout.getPayoutAccountId()).isNull();
		}

		@Test
		@DisplayName("PAID is final; PENDING cannot be marked paid")
		void illegalMoves() {
			Payout payout = Payout.forRelease(UUID.randomUUID(), seller, 500_000, NOW, NOW);

			assertCode(() -> payout.markPaid(UUID.randomUUID(), NOW), "PAYMENT_STATUS_CONFLICT");
			assertThat(PayoutStatus.PAID.canMoveTo(PayoutStatus.PENDING)).isFalse();
			assertThatThrownBy(() -> Payout.forRelease(UUID.randomUUID(), seller, 0, NOW, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		}

	}

	@Nested
	@DisplayName("Refund and RefundSchedule (FR-PM-08, PD-8)")
	class Refunds {

		@Test
		@DisplayName("a refund returns price + fee (510 000) and is due at once")
		void fullAmount() {
			Refund refund = Refund.of(heldSafe(), RefundReason.TRANSACTION_CANCELLED, null, NOW);

			assertThat(refund.getAmount()).isEqualTo(510_000);
			assertThat(refund.getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
			assertThat(refund.isDue(NOW)).isTrue();
			assertThat(refund.getRequestedBy()).isNull();
		}

		@Test
		@DisplayName("attempts at once, +1 min, +5 min, +30 min, +2 h, +6 h; the sixth failure gives up")
		void schedule() {
			Refund refund = Refund.of(heldSafe(), RefundReason.TRANSACTION_EXPIRED, null, NOW);
			Instant at = NOW;
			Duration[] waits = { Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
					Duration.ofHours(2), Duration.ofHours(6) };
			for (Duration wait : waits) {
				refund.record(RefundAttempt.failed("95"), at);
				assertThat(refund.getNextRetryAt()).isEqualTo(at.plus(wait));
				assertThat(refund.isDue(at.plus(wait).minusMillis(1))).isFalse();
				at = at.plus(wait);
			}
			refund.record(RefundAttempt.failed("95"), at);

			assertThat(refund.getStatus()).isEqualTo(PaymentStatus.REFUND_FAILED);
			assertThat(refund.getAttemptCount()).isEqualTo((short) RefundSchedule.MAX_ATTEMPTS);
			assertThat(refund.getNextRetryAt()).isNull();
			assertThat(refund.getLastError()).isEqualTo("95");
		}

		@Test
		@DisplayName("an \"in progress\" answer (VNPAY 94) does not use an attempt")
		void inProgressKeepsTheCount() {
			Refund refund = Refund.of(heldSafe(), RefundReason.TRANSACTION_CANCELLED, null, NOW);

			refund.record(RefundAttempt.inProgress("RF-1"), NOW);

			assertThat(refund.getAttemptCount()).isZero();
			assertThat(refund.getGatewayRefundId()).isEqualTo("RF-1");
			assertThat(refund.getNextRetryAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
		}

		@Test
		@DisplayName("DONE -> REFUNDED with the provider's id and the time; nothing more is recorded")
		void done() {
			Refund refund = Refund.of(heldSafe(), RefundReason.SANCTION, UUID.randomUUID(), NOW);

			refund.record(RefundAttempt.done("RF-9"), NOW.plusSeconds(3));

			assertThat(refund.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
			assertThat(refund.getCompletedAt()).isEqualTo(NOW.plusSeconds(3));
			assertThat(refund.isDue(NOW.plusSeconds(100))).isFalse();
			assertCode(() -> refund.record(RefundAttempt.done("RF-9"), NOW), "PAYMENT_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("Finance retries a REFUND_FAILED refund with a full set of attempts; not a pending one")
		void financeRetry() {
			Refund refund = Refund.of(heldSafe(), RefundReason.TRANSACTION_CANCELLED, null, NOW);
			assertCode(() -> refund.retryByFinance(NOW), "PAYMENT_STATUS_CONFLICT");
			for (int i = 0; i < RefundSchedule.MAX_ATTEMPTS; i++) {
				refund.record(RefundAttempt.failed("x".repeat(300)), NOW);
			}

			refund.retryByFinance(NOW.plusSeconds(1));

			assertThat(refund.getLastError()).hasSize(200);
			assertThat(refund.getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
			assertThat(refund.getAttemptCount()).isZero();
			assertThat(refund.isDue(NOW.plusSeconds(1))).isTrue();
		}

		@Test
		@DisplayName("the schedule has no next attempt after the sixth; attempts start at 1")
		void scheduleEdges() {
			assertThat(RefundSchedule.nextAttemptAfter(6, NOW)).isEqualTo(Optional.empty());
			assertThat(RefundSchedule.nextAttemptAfter(1, NOW)).contains(NOW.plus(Duration.ofMinutes(1)));
			assertThatThrownBy(() -> RefundSchedule.nextAttemptAfter(0, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		}

	}

	@Nested
	@DisplayName("PaymentCode")
	class Codes {

		@Test
		@DisplayName("10 characters without look-alikes; memo HL-<code> fits 25; fits VNPAY vnp_TxnRef")
		void shape() {
			PaymentCode code = PaymentCode.random(new Random(1));

			assertThat(code.value()).hasSize(10).matches("[A-Z2-9]+").doesNotContain("0", "O", "1", "I", "L");
			assertThat(code.transferMemo()).startsWith("HL-").hasSizeLessThanOrEqualTo(25);
		}

		@Test
		@DisplayName("a malformed code is refused")
		void malformed() {
			assertThatThrownBy(() -> new PaymentCode("abc")).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new PaymentCode("ABCDEFGHI0")).isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("CASH creates no payment row; the other methods do")
		void methods() {
			assertThat(PaymentMethod.CASH.createsPaymentRow()).isFalse();
			assertThat(PaymentMethod.SAFE_PAYMENT.createsPaymentRow()).isTrue();
		}

	}

}

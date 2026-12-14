package vn.edu.uit.nearby.nearby_backend.payment.domain.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment.ReleaseCondition;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentCode;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payout;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Refund;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumber;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumberCipher;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Bank;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.HolderName;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;

/**
 * NFR-27 property (SRS appendix D): for random sequences of success, failure, expiry,
 * late success, dispute, completion, cancellation, refund attempts and retries, and
 * payouts, every journal balances, the whole ledger sums to zero, no RELEASE is written
 * while a dispute is open, a refund always returns price + fee, a payment is captured and
 * paid out at most once, and a refunded payment leaves nothing on any account.
 */
@DisplayName("Ledger property (NFR-27, FR-PM-06, FR-PM-09)")
class LedgerPropertyTests {

	private static final int RUNS_PER_SEED = 300;

	private static final int STEPS = 40;

	private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");

	private static final AccountNumberCipher CIPHER = new AccountNumberCipher(new byte[32]);

	@ParameterizedTest(name = "seed {0}")
	@ValueSource(longs = { 1, 7, 42, 2026, 31337 })
	void randomHistoriesKeepTheLedgerBalanced(long seed) {
		Random random = new Random(seed);
		for (int run = 0; run < RUNS_PER_SEED; run++) {
			new Simulation(random).run();
		}
	}

	private static final class Simulation {

		private final Random random;

		private final List<LedgerJournal> ledger = new ArrayList<>();

		private final long price;

		private final Payment payment;

		private Instant now = START;

		private boolean disputeOpen;

		private boolean completed;

		private boolean cancelled;

		private Refund refund;

		private Payout payout;

		Simulation(Random random) {
			this.random = random;
			this.price = 10_000 + random.nextInt(5_000_000);
			long fee = Math.round(price * 0.02);
			this.payment = Payment.startSafe(new Payment.SafeStart(UUID.randomUUID(), UUID.randomUUID(),
					UUID.randomUUID(), price, fee, "SANDBOX", PaymentCode.random(random), Duration.ofMinutes(15)), now);
		}

		void run() {
			for (int step = 0; step < STEPS; step++) {
				now = now.plusSeconds(1 + random.nextInt(3_600));
				try {
					act(random.nextInt(10));
				}
				catch (BusinessException ignored) {
					// an action the state machine refuses changes nothing; the invariants
					// below must still hold
				}
				checkInvariants();
			}
		}

		private void act(int action) {
			switch (action) {
				case 0 -> succeed();
				case 1 -> payment.fail("51", now);
				case 2 -> payment.expire(null, now);
				case 3 -> disputeOpen = !disputeOpen;
				case 4 -> complete();
				case 5 -> cancel();
				case 6, 7 -> attemptRefund();
				case 8 -> retryRefund();
				default -> payOut();
			}
		}

		private void succeed() {
			if (payment.isLateSuccessCandidate()) {
				payment.recordLateCapture("GW-" + random.nextInt(), now);
				ledger.add(Journals.capture(subject()));
				refund = Refund.of(payment, RefundReason.TRANSACTION_EXPIRED, null, now);
				ledger.add(Journals.refundRequest(subject(), refund.getId()));
				return;
			}
			payment.succeed("GW-" + random.nextInt(), now);
			ledger.add(Journals.capture(subject()));
		}

		private void complete() {
			if (cancelled) {
				return;
			}
			completed = true;
			if (payment.getStatus() == PaymentStatus.SUCCEEDED_HELD
					&& payment.release(new ReleaseCondition(true, disputeOpen), now)) {
				ledger.add(Journals.release(subject()));
				payout = Payout.forRelease(payment.getId(), payment.getPayeeId(), payment.getAmount(), now, now);
			}
		}

		private void cancel() {
			if (completed || cancelled) {
				return;
			}
			cancelled = true;
			if (payment.getStatus() == PaymentStatus.SUCCEEDED_HELD) {
				payment.startRefund(now);
				refund = Refund.of(payment, RefundReason.TRANSACTION_CANCELLED, null, now);
				ledger.add(Journals.refundRequest(subject(), refund.getId()));
			}
			else if (payment.getStatus() == PaymentStatus.PENDING) {
				payment.expire(Payment.CANCELLED_WITH_TRANSACTION, now);
			}
		}

		private void attemptRefund() {
			if (refund == null || !refund.isPending()) {
				return;
			}
			RefundAttempt attempt = switch (random.nextInt(3)) {
				case 0 -> RefundAttempt.done("RF-" + random.nextInt());
				case 1 -> RefundAttempt.inProgress(null);
				default -> RefundAttempt.failed("95");
			};
			refund.record(attempt, now);
			if (refund.getStatus() == PaymentStatus.REFUNDED) {
				payment.refundSettled(now);
				ledger.add(Journals.refundSettle(subject(), refund.getId()));
			}
			else if (refund.getStatus() == PaymentStatus.REFUND_FAILED) {
				payment.refundGaveUp(now);
			}
		}

		private void retryRefund() {
			if (refund != null && refund.getStatus() == PaymentStatus.REFUND_FAILED) {
				refund.retryByFinance(now);
				payment.retryRefund(now);
			}
		}

		private void payOut() {
			if (payout == null || payout.getStatus() != PayoutStatus.PENDING) {
				return;
			}
			PayoutAccount account = PayoutAccount.open(payment.getPayeeId(),
					new Bank("970436", "VCB", "Vietcombank", "Vietcombank"), AccountNumber.of("0123456789"),
					HolderName.of("Nguyen Van A"), CIPHER, Duration.ZERO, now);
			payout.addToBatch("B-1", account, now);
			payout.markPaid(UUID.randomUUID(), now);
			ledger.add(Journals.payout(subject(), payout.getId()));
		}

		private void checkInvariants() {
			Map<LedgerAccount, Long> balances = new EnumMap<>(LedgerAccount.class);
			for (LedgerJournal journal : ledger) {
				assertThat(journal.lines().stream().mapToLong(LedgerLine::signedAmount).sum()).isZero();
				journal.lines().forEach(line -> balances.merge(line.account(), line.signedAmount(), Long::sum));
			}
			assertThat(balances.values().stream().mapToLong(Long::longValue).sum()).isZero();
			assertThat(count(JournalType.CAPTURE)).isLessThanOrEqualTo(1);
			assertThat(count(JournalType.RELEASE)).isLessThanOrEqualTo(1);
			assertThat(count(JournalType.PAYOUT)).isLessThanOrEqualTo(count(JournalType.RELEASE));
			assertThat(count(JournalType.RELEASE) + count(JournalType.REFUND_REQUEST)).isLessThanOrEqualTo(1);
			if (disputeOpen && payment.getStatus() == PaymentStatus.SUCCEEDED_HELD) {
				assertThat(count(JournalType.RELEASE)).isZero();
			}
			ledger.stream()
				.filter(journal -> journal.type() == JournalType.REFUND_REQUEST)
				.forEach(journal -> assertThat(journal.totalDebit()).isEqualTo(payment.totalAmount()));
			if (count(JournalType.REFUND_SETTLE) == 1) {
				assertThat(balances.values()).allMatch(balance -> balance == 0);
			}
		}

		private long count(JournalType type) {
			return ledger.stream().filter(journal -> journal.type() == type).count();
		}

		private Journals.Subject subject() {
			return new Journals.Subject(payment.getId(), payment.getTransactionId(), payment.getPayerId(),
					payment.getPayeeId(), payment.getAmount(), payment.getFee());
		}

	}

}

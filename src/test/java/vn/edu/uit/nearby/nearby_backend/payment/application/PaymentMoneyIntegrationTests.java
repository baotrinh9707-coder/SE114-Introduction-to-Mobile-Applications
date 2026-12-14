package vn.edu.uit.nearby.nearby_backend.payment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static vn.edu.uit.nearby.nearby_backend.payment.application.PaymentFlowIntegrationTests.assertCode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import vn.edu.uit.nearby.nearby_backend.identity.AccountDeleted;
import vn.edu.uit.nearby.nearby_backend.identity.AccountDeletionBlocker;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.payment.FinanceOperations;
import vn.edu.uit.nearby.nearby_backend.payment.FinanceOperations.PayoutBatch;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentLookup;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentTestSupport;
import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.RefundRequests;
import vn.edu.uit.nearby.nearby_backend.payment.RefundRequests.RefundOutcome;
import vn.edu.uit.nearby.nearby_backend.payment.application.PayoutAccountService.SaveAccount;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackReply;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.OrderStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundAttempt;
import vn.edu.uit.nearby.nearby_backend.payment.domain.RefundSchedule;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionExpired;

/**
 * The money side against PostgreSQL: callbacks (UC-PM-07, FR-PM-05, NFR-32), the status
 * query (FP6), release and payout (UC-SY-13, FR-PM-07, FR-PM-09), refunds (FR-PM-08),
 * Finance batches (FR-AD-09), the payout account (FR-PM-02), the ledger (FR-PM-06,
 * NFR-27) and the facades for other modules (ID-W3, PM-W1).
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentMoneyIntegrationTests extends PaymentTestSupport {

	private static final Duration WAIT = Duration.ofSeconds(10);

	@Autowired
	SafePaymentService safePayments;

	@Autowired
	CallbackService callbacks;

	@Autowired
	PaymentStatusQuery statusQuery;

	@Autowired
	ReleaseService releases;

	@Autowired
	RefundService refunds;

	@Autowired
	PaymentJobs jobs;

	@Autowired
	FinanceOperations finance;

	@Autowired
	FinanceService financeService;

	@Autowired
	PayoutAccountService accounts;

	@Autowired
	List<AccountDeletionBlocker> deletionBlockers;

	@Autowired
	RefundRequests refundRequests;

	@Autowired
	PaymentLookup lookup;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private Payment pending(UUID transaction) {
		chooseMethod(transaction, "SAFE_PAYMENT");
		return safePayments.start(buyer, transaction, "127.0.0.1");
	}

	private Payment pending() {
		return pending(acceptedTransaction(buyer, seller, PRICE));
	}

	private CallbackReply pay(Payment payment, String transactionNo) {
		return callbacks.handle("sandbox",
				signedSandboxCallback(sandboxBody(payment.getGatewayOrderId(), transactionNo, 510_000, "PAID")));
	}

	private Payment held() {
		Payment payment = pending();
		pay(payment, "TXN-" + payment.getGatewayOrderId());
		return payment;
	}

	@Nested
	@DisplayName("UC-PM-07 callback (FR-PM-05, NFR-32)")
	class Callbacks {

		@Test
		@DisplayName("FR-PM-05 acceptance: the same IPN 5 times changes the state once and writes one journal; "
				+ "every copy is stored, the replays as DUPLICATE")
		void sameIpnFiveTimes() {
			Payment payment = pending();
			String transactionNo = "TXN-" + payment.getGatewayOrderId();

			List<String> replies = new ArrayList<>();
			for (int i = 0; i < 5; i++) {
				replies.add(pay(payment, transactionNo).body());
			}

			assertThat(replies.getFirst()).contains("APPLIED");
			assertThat(replies.subList(1, 5)).allMatch(reply -> reply.contains("DUPLICATE"));
			assertThat(paymentStatus(payment.getId())).isEqualTo("SUCCEEDED_HELD");
			assertThat(journals(payment.getId(), "CAPTURE")).isOne();
			assertThat(balance(payment.getId(), "GATEWAY_CLEARING")).isEqualTo(510_000);
			assertThat(balance(payment.getId(), "ESCROW_LIABILITY")).isEqualTo(-510_000);
			assertThat(webhookRows(payment.getGatewayOrderId(), "APPLIED")).isOne();
			assertThat(webhookRows(payment.getGatewayOrderId(), "DUPLICATE")).isEqualTo(4);
			assertThat(transactionPaymentStatus(payment.getTransactionId())).isEqualTo("SUCCEEDED_HELD");
		}

		@Test
		@DisplayName("NFR-32: a forged signature is REJECTED, answered as invalid, and changes nothing")
		void forged() {
			Payment payment = pending();

			CallbackReply reply = callbacks.handle("sandbox",
					forgedSandboxCallback(sandboxBody(payment.getGatewayOrderId(), "TXN-F", 510_000, "PAID")));

			assertThat(reply.httpStatus()).isEqualTo(401);
			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
			assertThat(webhookRows(payment.getGatewayOrderId(), "REJECTED")).isOne();
			assertThat(journals(payment.getId(), "CAPTURE")).isZero();
		}

		@Test
		@DisplayName("NFR-32: a body modified after signing is rejected")
		void modified() {
			Payment payment = pending();
			String body = sandboxBody(payment.getGatewayOrderId(), "TXN-M", 510_000, "PAID");
			var signed = signedSandboxCallback(body);
			var modified = new vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackRequest(
					"POST", null, body.replace("510000", "1").getBytes(), signed.headers(), "127.0.0.1", Instant.now());

			assertThat(callbacks.handle("sandbox", modified).httpStatus()).isEqualTo(401);
			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
		}

		@Test
		@DisplayName("a signed but wrong amount is never a success (AMOUNT_MISMATCH, Finance warned)")
		void wrongAmount(CapturedOutput output) {
			Payment payment = pending();

			CallbackReply reply = callbacks.handle("sandbox",
					signedSandboxCallback(sandboxBody(payment.getGatewayOrderId(), "TXN-W", 500_000, "PAID")));

			assertThat(reply.httpStatus()).isEqualTo(422);
			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
			assertThat(output).contains("not marked paid, Finance must check");
		}

		@Test
		@DisplayName("an unknown order is IGNORED and answered as not found; an unknown provider is 404")
		void unknownOrder() {
			CallbackReply reply = callbacks.handle("sandbox",
					signedSandboxCallback(sandboxBody("ZZZZZZZZZZ", "TXN-U", 510_000, "PAID")));

			assertThat(reply.httpStatus()).isEqualTo(404);
			assertCode(() -> callbacks.handle("momo", signedSandboxCallback("{}")), "PAYMENT_PROVIDER_UNKNOWN");
		}

		@Test
		@DisplayName("UC-PM-05 E4: the provider's failure -> FAILED; a new payment may start (A3)")
		void failure() {
			Payment payment = pending();

			callbacks.handle("sandbox",
					signedSandboxCallback(sandboxBody(payment.getGatewayOrderId(), "TXN-X", 510_000, "FAILED")));

			assertThat(paymentStatus(payment.getId())).isEqualTo("FAILED");
			assertThat(safePayments.start(buyer, payment.getTransactionId(), "127.0.0.1").getStatus().name())
				.isEqualTo("PENDING");
		}

		@Test
		@DisplayName("FR-PM-05 / PD-11: a success for an EXPIRED payment is IGNORED (LATE_SUCCESS), captured and "
				+ "refunded in full automatically")
		void lateSuccess() {
			Payment payment = pending();
			deliver(new TransactionCancelled(payment.getTransactionId(), UUID.randomUUID(), buyer, seller, "OTHER",
					buyer, null, false, Instant.now()));
			await().atMost(WAIT).untilAsserted(() -> assertThat(paymentStatus(payment.getId())).isEqualTo("EXPIRED"));

			CallbackReply reply = pay(payment, "TXN-LATE-" + payment.getGatewayOrderId());

			assertThat(reply.httpStatus()).isEqualTo(200);
			assertThat(paymentStatus(payment.getId())).isEqualTo("EXPIRED");
			assertThat(journals(payment.getId(), "CAPTURE")).isOne();
			assertThat(journals(payment.getId(), "REFUND_REQUEST")).isOne();
			assertThat(jdbc.sql("SELECT reason FROM refunds WHERE payment_id = :id")
				.param("id", payment.getId())
				.query(String.class)
				.single()).isEqualTo("TRANSACTION_CANCELLED");
			assertThat(jdbc.sql("SELECT error_message FROM payment_webhook_events WHERE raw_payload LIKE :p")
				.param("p", "%TXN-LATE-" + payment.getGatewayOrderId() + "%")
				.query(String.class)
				.single()).isEqualTo("LATE_SUCCESS");
			refunds.attemptDue(Instant.now());
			assertThat(balance(payment.getId(), "GATEWAY_CLEARING")).isZero();
			assertThat(balance(payment.getId(), "REFUND_PAYABLE")).isZero();
		}

		@Test
		@DisplayName("NFR-32: a signed payment time older than the link + 5 minutes is not applied directly; the "
				+ "status query decides")
		void staleSignedTime() {
			Payment payment = pending();
			String transactionNo = "TXN-S-" + payment.getGatewayOrderId();
			String body = "{\"orderId\":\"" + payment.getGatewayOrderId() + "\",\"transactionNo\":\"" + transactionNo
					+ "\",\"amount\":510000,\"status\":\"PAID\",\"paidAt\":\""
					+ payment.getExpiresAt().plus(Duration.ofMinutes(6)) + "\"}";

			callbacks.handle("sandbox", signedSandboxCallback(body));
			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
			sandbox.scriptOrder(payment.getGatewayOrderId(),
					new OrderStatus(OrderStatus.State.PAID, transactionNo, 510_000L, null));
			callbacks.handle("sandbox", signedSandboxCallback(body));

			assertThat(paymentStatus(payment.getId())).isEqualTo("SUCCEEDED_HELD");
			assertThat(jdbc
				.sql("SELECT count(*) FROM payment_webhook_events WHERE error_message = 'STALE_SIGNED_TIME' "
						+ "AND raw_payload LIKE :p")
				.param("p", "%" + transactionNo + "%")
				.query(Long.class)
				.single()).isEqualTo(2);
		}

		@Test
		@DisplayName("the callback and the status query seeing the same success at once apply it once (row lock)")
		void concurrentSuccess() throws Exception {
			Payment payment = pending();
			String transactionNo = "TXN-C-" + payment.getGatewayOrderId();
			sandbox.scriptOrder(payment.getGatewayOrderId(),
					new OrderStatus(OrderStatus.State.PAID, transactionNo, 510_000L, null));
			CountDownLatch start = new CountDownLatch(1);
			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				Callable<Object> ipn = () -> {
					start.await();
					return pay(payment, transactionNo);
				};
				Callable<Object> query = () -> {
					start.await();
					return statusQuery.runAt(payment.getCreatedAt().plus(Duration.ofMinutes(6)));
				};
				List<Future<Object>> results = List.of(pool.submit(ipn), pool.submit(query));
				start.countDown();
				for (Future<Object> result : results) {
					result.get(30, TimeUnit.SECONDS);
				}
			}
			finally {
				pool.shutdownNow();
			}

			assertThat(paymentStatus(payment.getId())).isEqualTo("SUCCEEDED_HELD");
			assertThat(journals(payment.getId(), "CAPTURE")).isOne();
		}

	}

	@Nested
	@DisplayName("FP6 status query and expiry (FR-PM-05, UC-PM-05 A2/E5)")
	class StatusQuery {

		@Test
		@DisplayName("not queried in the first 5 minutes; PAID at the provider -> SUCCEEDED_HELD like an IPN")
		void paidByQuery() {
			Payment payment = pending();
			sandbox.scriptOrder(payment.getGatewayOrderId(),
					new OrderStatus(OrderStatus.State.PAID, "Q-" + payment.getGatewayOrderId(), 510_000L, null));

			statusQuery.runAt(payment.getCreatedAt().plus(Duration.ofMinutes(4)));
			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
			statusQuery.runAt(payment.getCreatedAt().plus(Duration.ofMinutes(5)));

			assertThat(paymentStatus(payment.getId())).isEqualTo("SUCCEEDED_HELD");
			assertThat(journals(payment.getId(), "CAPTURE")).isOne();
		}

		@Test
		@DisplayName("still unpaid 5 minutes after the 15-minute link: EXPIRED, no journal; before that it waits")
		void expires() {
			Payment payment = pending();

			statusQuery.runAt(payment.getCreatedAt().plus(Duration.ofMinutes(19)));
			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
			statusQuery.runAt(payment.getCreatedAt().plus(Duration.ofMinutes(20)));

			assertThat(paymentStatus(payment.getId())).isEqualTo("EXPIRED");
			assertThat(transactionPaymentStatus(payment.getTransactionId())).isEqualTo("EXPIRED");
			assertThat(journals(payment.getId(), "CAPTURE")).isZero();
		}

		@Test
		@DisplayName("the provider unreachable: the query is recorded and the payment stays PENDING")
		void providerDown() {
			Payment payment = pending();
			sandbox.setUnavailable(true);

			statusQuery.runAt(payment.getCreatedAt().plus(Duration.ofMinutes(6)));

			assertThat(paymentStatus(payment.getId())).isEqualTo("PENDING");
			assertThat(jdbc.sql("SELECT last_status_query_at IS NOT NULL FROM payments WHERE id = :id")
				.param("id", payment.getId())
				.query(Boolean.class)
				.single()).isTrue();
		}

	}

	@Nested
	@DisplayName("UC-SY-13 release and payout (FR-PM-07, FR-PM-09)")
	class Release {

		@Test
		@DisplayName("FR-PM-07 acceptance: COMPLETED -> RELEASED, RELEASE journal, exactly one payout, even when "
				+ "the event comes twice")
		void released() {
			payoutAccount(seller, Duration.ZERO);
			Payment payment = held();
			setTransaction(payment.getTransactionId(), "COMPLETED", false);
			TransactionCompleted event = new TransactionCompleted(payment.getTransactionId(), UUID.randomUUID(), buyer,
					seller, PRICE, false, Instant.now());

			deliver(event);
			deliver(event);

			await().atMost(WAIT).untilAsserted(() -> assertThat(paymentStatus(payment.getId())).isEqualTo("RELEASED"));
			assertThat(journals(payment.getId(), "RELEASE")).isOne();
			assertThat(balance(payment.getId(), "SELLER_PAYABLE")).isEqualTo(-500_000);
			assertThat(balance(payment.getId(), "PLATFORM_FEE_REVENUE")).isEqualTo(-10_000);
			assertThat(payouts(payment.getId())).isOne();
			assertThat(jdbc.sql("SELECT amount FROM payouts WHERE payment_id = :id")
				.param("id", payment.getId())
				.query(Long.class)
				.single()).isEqualTo(500_000);
		}

		@Test
		@DisplayName("FR-PM-09 acceptance: with a dispute open there is no RELEASED payment and no payout; the job "
				+ "releases after the dispute ends")
		void disputeHolds() {
			Payment payment = held();
			setTransaction(payment.getTransactionId(), "COMPLETED", true);

			releases.releaseForTransaction(payment.getTransactionId());
			releases.releaseDue();

			assertThat(paymentStatus(payment.getId())).isEqualTo("SUCCEEDED_HELD");
			assertThat(payouts(payment.getId())).isZero();
			assertThat(journals(payment.getId(), "RELEASE")).isZero();
			setTransaction(payment.getTransactionId(), "COMPLETED", false);
			releases.releaseDue();
			assertThat(paymentStatus(payment.getId())).isEqualTo("RELEASED");
		}

		@Test
		@DisplayName("FR-PM-07 E1: no payout account -> the payout stays PENDING and is not batched")
		void noAccount() {
			Payment payment = held();
			setTransaction(payment.getTransactionId(), "COMPLETED", false);
			releases.releaseForTransaction(payment.getTransactionId());

			PayoutBatch batch = finance.createPayoutBatch(UUID.randomUUID());

			assertThat(batch.lines()).noneMatch(line -> line.sellerId().equals(seller));
			assertThat(payoutStatus(payment.getId())).isEqualTo("PENDING");
		}

		@Test
		@DisplayName("FR-PM-02 acceptance: a payout within 24 h of an account change stays PENDING; afterwards "
				+ "Finance batches it and marks it paid: PAID, PAYOUT journal, the ledger of the payment balanced")
		void lockedThenPaid() {
			payoutAccount(seller, Duration.ofHours(24));
			Payment payment = held();
			setTransaction(payment.getTransactionId(), "COMPLETED", false);
			releases.releaseForTransaction(payment.getTransactionId());

			assertThat(finance.createPayoutBatch(UUID.randomUUID()).lines())
				.noneMatch(line -> line.sellerId().equals(seller));
			jdbc.sql("UPDATE payout_accounts SET payout_locked_until = now() - interval '1 minute' WHERE user_id = :s")
				.param("s", seller)
				.update();
			jdbc.sql("UPDATE payouts SET scheduled_at = now() - interval '1 minute' WHERE payment_id = :p")
				.param("p", payment.getId())
				.update();
			UUID financeUser = UUID.randomUUID();
			PayoutBatch batch = finance.createPayoutBatch(financeUser);

			assertThat(batch.lines()).anySatisfy(line -> {
				assertThat(line.sellerId()).isEqualTo(seller);
				assertThat(line.maskedAccountNumber()).isEqualTo("•••• 6789");
			});
			assertThat(financeService.payoutBatchCsv(batch.batchRef())).contains("•••• 6789")
				.doesNotContain(ACCOUNT_NUMBER);
			finance.markPayoutBatchPaid(batch.batchRef(), financeUser);

			assertThat(payoutStatus(payment.getId())).isEqualTo("PAID");
			assertThat(journals(payment.getId(), "PAYOUT")).isOne();
			assertThat(balance(payment.getId(), "SELLER_PAYABLE")).isZero();
			assertThat(balance(payment.getId(), "GATEWAY_CLEARING")).isEqualTo(10_000);
			assertThat(unbalancedJournals(payment.getId())).isZero();
			assertCode(() -> finance.payoutBatch("PB-NONE"), "PAYOUT_BATCH_NOT_FOUND");
		}

		@Test
		@DisplayName("a payout the bank refused goes back to PENDING when the seller saves an account")
		void failedPayoutRequeued() {
			User sellerUser = registeredUser();
			UUID sellerId = sellerUser.getId();
			payoutAccount(sellerId, Duration.ZERO);
			UUID transaction = acceptedTransaction(buyer, sellerId, PRICE);
			Payment payment = pending(transaction);
			pay(payment, "TXN-" + payment.getGatewayOrderId());
			setTransaction(transaction, "COMPLETED", false);
			releases.releaseForTransaction(transaction);
			PayoutBatch batch = finance.createPayoutBatch(UUID.randomUUID());
			UUID payoutId = batch.lines()
				.stream()
				.filter(line -> line.sellerId().equals(sellerId))
				.findFirst()
				.orElseThrow()
				.payoutId();

			finance.markPayoutFailed(payoutId, "Account closed", UUID.randomUUID());
			assertThat(payoutStatus(payment.getId())).isEqualTo("FAILED");
			accounts.save(new SaveAccount(sellerId, "970415", "9876543210", "Nguyen Van B", PASSWORD));

			assertThat(payoutStatus(payment.getId())).isEqualTo("PENDING");
		}

	}

	@Nested
	@DisplayName("FR-PM-08 refund")
	class Refunds {

		@Test
		@DisplayName("FR-PM-08 acceptance: cancel while HELD -> REFUND_PENDING, refund = price + fee, then "
				+ "REFUNDED with both journals; the event twice changes nothing")
		void refunded() {
			Payment payment = held();
			TransactionCancelled cancelled = new TransactionCancelled(payment.getTransactionId(), UUID.randomUUID(),
					buyer, seller, "OTHER", seller, null, false, Instant.now());

			deliver(cancelled);
			deliver(cancelled);

			await().atMost(WAIT)
				.untilAsserted(() -> assertThat(paymentStatus(payment.getId())).isEqualTo("REFUND_PENDING"));
			assertThat(refundAmount(payment.getId())).isEqualTo(510_000);
			assertThat(journals(payment.getId(), "REFUND_REQUEST")).isOne();
			refunds.attemptDue(Instant.now());

			assertThat(paymentStatus(payment.getId())).isEqualTo("REFUNDED");
			assertThat(transactionPaymentStatus(payment.getTransactionId())).isEqualTo("REFUNDED");
			assertThat(journals(payment.getId(), "REFUND_SETTLE")).isOne();
			assertThat(balance(payment.getId(), "GATEWAY_CLEARING")).isZero();
			assertThat(balance(payment.getId(), "ESCROW_LIABILITY")).isZero();
			assertThat(balance(payment.getId(), "REFUND_PAYABLE")).isZero();
		}

		@Test
		@DisplayName("a sanction refunds with reason SANCTION; an expiry with TRANSACTION_EXPIRED")
		void reasons() {
			Payment sanctioned = held();
			deliver(new TransactionCancelled(sanctioned.getTransactionId(), UUID.randomUUID(), buyer, seller, "OTHER",
					null, "SANCTION", false, Instant.now()));
			Payment expired = held();
			deliver(new TransactionExpired(expired.getTransactionId(), UUID.randomUUID(), buyer, seller,
					Instant.now()));

			await().atMost(WAIT).untilAsserted(() -> {
				assertThat(refundReason(sanctioned.getId())).isEqualTo("SANCTION");
				assertThat(refundReason(expired.getId())).isEqualTo("TRANSACTION_EXPIRED");
			});
		}

		@Test
		@DisplayName("PD-8: six failed attempts -> REFUND_FAILED for Finance, with the buyer (BG-1); Finance retries -> REFUNDED")
		void outOfAttempts() {
			refunds.attemptDue(Instant.now().plus(Duration.ofDays(1)));
			Payment payment = held();
			refunds.closeForTransaction(payment.getTransactionId(), RefundReason.TRANSACTION_CANCELLED, null);
			RefundAttempt[] failures = new RefundAttempt[RefundSchedule.MAX_ATTEMPTS];
			java.util.Arrays.fill(failures, RefundAttempt.failed("95"));
			sandbox.scriptRefunds(failures);

			Instant at = Instant.now();
			for (int i = 0; i < RefundSchedule.MAX_ATTEMPTS; i++) {
				refunds.attemptDue(at);
				at = at.plus(Duration.ofHours(7));
			}

			assertThat(paymentStatus(payment.getId())).isEqualTo("REFUND_FAILED");
			UUID refundId = jdbc.sql("SELECT id FROM refunds WHERE payment_id = :id")
				.param("id", payment.getId())
				.query(UUID.class)
				.single();
			assertThat(finance.refunds("REFUND_FAILED", null, 100).items()).anySatisfy(refund -> {
				assertThat(refund.refundId()).isEqualTo(refundId);
				assertThat(refund.buyerId()).as("BG-1: the refund names its payer").isEqualTo(payment.getPayerId());
			});
			assertThat(finance.retryRefund(refundId, UUID.randomUUID()).buyerId()).isEqualTo(payment.getPayerId());
			refunds.attemptDue(Instant.now());
			assertThat(paymentStatus(payment.getId())).isEqualTo("REFUNDED");
			assertCode(() -> finance.retryRefund(UUID.randomUUID(), UUID.randomUUID()), "REFUND_NOT_FOUND");
		}

		@Test
		@DisplayName("UC-PM-05 E6: cancelled while PENDING -> EXPIRED, nothing to refund; a QR is VOIDED")
		void closesWithoutMoney() {
			Payment payment = pending();

			RefundOutcome outcome = refundRequests.request(payment.getTransactionId(), RefundReason.DISPUTE_UPHELD,
					UUID.randomUUID());

			assertThat(outcome).isEqualTo(RefundOutcome.CLOSED_WITHOUT_MONEY);
			assertThat(paymentStatus(payment.getId())).isEqualTo("EXPIRED");
			assertThat(refundRequests.request(UUID.randomUUID(), RefundReason.DISPUTE_UPHELD, null))
				.isEqualTo(RefundOutcome.NOTHING_TO_REFUND);
		}

		@Test
		@DisplayName("PM-W1: Moderation's refund after the release is 409 PAYMENT_ALREADY_RELEASED; twice is "
				+ "ALREADY_REFUNDING")
		void moderationFacade() {
			Payment released = held();
			setTransaction(released.getTransactionId(), "COMPLETED", false);
			releases.releaseForTransaction(released.getTransactionId());
			Payment disputed = held();

			assertCode(() -> refundRequests.request(released.getTransactionId(), RefundReason.DISPUTE_UPHELD, null),
					"PAYMENT_ALREADY_RELEASED");
			assertThat(
					refundRequests.request(disputed.getTransactionId(), RefundReason.DISPUTE_UPHELD, UUID.randomUUID()))
				.isEqualTo(RefundOutcome.REFUND_STARTED);
			assertThat(refundRequests.request(disputed.getTransactionId(), RefundReason.DISPUTE_UPHELD, null))
				.isEqualTo(RefundOutcome.ALREADY_REFUNDING);
			assertThat(lookup.latestForTransaction(disputed.getTransactionId()).orElseThrow().status())
				.isEqualTo("REFUND_PENDING");
		}

	}

	@Nested
	@DisplayName("FR-PM-02 payout account")
	class Accounts {

		@Test
		@DisplayName("FR-PM-02 acceptance: the number never appears in clear in the response or the log; the "
				+ "database keeps cipher text and last4; a change deactivates the old account")
		void neverInClear(CapturedOutput output) {
			User user = registeredUser();

			var first = accounts
				.save(new SaveAccount(user.getId(), "970436", "0123 456 789", "Nguyễn Văn A", PASSWORD));
			var second = accounts.save(new SaveAccount(user.getId(), "970415", "1112223334", "Nguyễn Văn A", PASSWORD));

			assertThat(first.maskedAccountNumber()).isEqualTo("•••• 6789");
			assertThat(second.bankName()).isEqualTo("VietinBank");
			assertThat(second.accountHolderName()).isEqualTo("NGUYEN VAN A");
			assertThat(second.payoutLockedUntil()).isAfter(Instant.now().plus(Duration.ofHours(23)));
			assertThat(first.toString() + second).doesNotContain(ACCOUNT_NUMBER, "1112223334");
			assertThat(output).doesNotContain(ACCOUNT_NUMBER).doesNotContain("1112223334");
			assertThat(jdbc.sql("SELECT count(*) FROM payout_accounts WHERE user_id = :u AND active")
				.param("u", user.getId())
				.query(Long.class)
				.single()).isOne();
			assertThat(jdbc
				.sql("SELECT position(convert_to('1112223334', 'UTF8') in account_number_enc) "
						+ "FROM payout_accounts WHERE user_id = :u AND active")
				.param("u", user.getId())
				.query(Integer.class)
				.single()).isZero();
			assertThat(accounts.current(user.getId())).isPresent();
		}

		@Test
		@DisplayName("wrong password 400 CURRENT_PASSWORD_INVALID; unknown bank 400 INVALID_BANK; bad number 400 "
				+ "INVALID_ACCOUNT_NUMBER")
		void errors() {
			User user = registeredUser();

			assertCode(() -> accounts.save(new SaveAccount(user.getId(), "970436", "0123456789", "A", "wrong")),
					"CURRENT_PASSWORD_INVALID");
			assertCode(() -> accounts.save(new SaveAccount(user.getId(), "111111", "0123456789", "A", PASSWORD)),
					"INVALID_BANK");
			assertCode(() -> accounts.save(new SaveAccount(user.getId(), "970436", "12ab", "A", PASSWORD)),
					"INVALID_ACCOUNT_NUMBER");
			assertThat(accounts.banks()).hasSizeGreaterThan(40);
		}

		@Test
		@DisplayName("R6: AccountDeleted shreds the payout accounts; delivered twice it changes nothing more")
		void forgottenWithTheAccount() {
			payoutAccount(seller, Duration.ZERO);

			deliver(new AccountDeleted(seller, Instant.now()));
			deliver(new AccountDeleted(seller, Instant.now()));

			await().atMost(WAIT)
				.untilAsserted(() -> assertThat(
						jdbc.sql("SELECT length(account_number_enc) FROM payout_accounts WHERE user_id = :u")
							.param("u", seller)
							.query(Integer.class)
							.single())
					.isZero());
			assertThat(accounts.current(seller)).isEmpty();
		}

	}

	@Nested
	@DisplayName("facades and jobs")
	class Facades {

		@Test
		@DisplayName("ID-W3 (FR-ID-16): held money blocks both parties' deletion; a waiting payout the seller's")
		void deletionBlockers() {
			Payment payment = held();

			assertThat(deletionBlockers).flatExtracting(blocker -> blocker.pendingObligations(buyer))
				.contains("PAYMENT_HELD");
			setTransaction(payment.getTransactionId(), "COMPLETED", false);
			releases.releaseForTransaction(payment.getTransactionId());
			assertThat(deletionBlockers).flatExtracting(blocker -> blocker.pendingObligations(seller))
				.containsExactly("PAYOUT_PENDING");
			assertThat(deletionBlockers).flatExtracting(blocker -> blocker.pendingObligations(buyer)).isEmpty();
		}

		@Test
		@DisplayName("the jobs run: status query, refunds, release sweep; callbacks older than 24 months are deleted")
		void jobs() {
			jobs.queryPendingPayments();
			jobs.retryRefunds();
			jobs.releaseCompleted();
			jdbc.sql("""
					INSERT INTO payment_webhook_events (id, provider, gateway_event_id, event_type, raw_payload,
					                                    signature_valid, received_at)
					VALUES (:id, 'SANDBOX', 'OLD', 'PAYMENT_SUCCESS', 'old', true, now() - interval '25 months')""")
				.param("id", UUID.randomUUID())
				.update();

			jobs.purgeOldCallbacks();

			assertThat(jdbc.sql("SELECT count(*) FROM payment_webhook_events WHERE raw_payload = 'old'")
				.query(Long.class)
				.single()).isZero();
			assertThat(finance.payments("SUCCEEDED_HELD", null, 5).items()).hasSizeLessThanOrEqualTo(5);
			assertCode(() -> finance.payments("PAID", null, 5), "VALIDATION_FAILED");
		}

	}

	private long payouts(UUID paymentId) {
		return jdbc.sql("SELECT count(*) FROM payouts WHERE payment_id = :id")
			.param("id", paymentId)
			.query(Long.class)
			.single();
	}

	private String payoutStatus(UUID paymentId) {
		return jdbc.sql("SELECT status FROM payouts WHERE payment_id = :id")
			.param("id", paymentId)
			.query(String.class)
			.single();
	}

	private long refundAmount(UUID paymentId) {
		return jdbc.sql("SELECT amount FROM refunds WHERE payment_id = :id")
			.param("id", paymentId)
			.query(Long.class)
			.single();
	}

	private String refundReason(UUID paymentId) {
		return jdbc.sql("SELECT reason FROM refunds WHERE payment_id = :id")
			.param("id", paymentId)
			.query(String.class)
			.single();
	}

}

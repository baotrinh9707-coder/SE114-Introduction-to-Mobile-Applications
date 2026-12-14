package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * V18: the CHECKs, unique keys, partial unique indexes and ledger triggers of the six
 * payment tables (data dictionary 4.2 module payment, integrity rules 4.3, FR-PM-06).
 */
@IntegrationTest
class PaymentSchemaIntegrationTests {

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Test
	@DisplayName("the seven payment.* parameters of tab:params are seeded")
	void parametersAreSeeded() {
		assertThat(jdbc.sql("SELECT key, value FROM app_parameters WHERE key LIKE 'payment.%'")
			.query((rs, row) -> rs.getString(1) + "=" + rs.getString(2))
			.list()).containsExactlyInAnyOrder("payment.safe_fee_rate=0.02", "payment.safe_min_vnd=10000",
					"payment.safe_max_vnd=50000000", "payment.link_ttl_minutes=15",
					"payment.payout_lock_hours_after_change=24", "payment.webhook_retention_months=24",
					"payment.record_retention_years=10");
	}

	@Nested
	@DisplayName("payout_accounts")
	class PayoutAccounts {

		@Test
		@DisplayName("one active account per user; inactive ones may stay")
		void oneActivePerUser() {
			UUID user = UUID.randomUUID();
			UUID old = insertAccount(user);
			jdbc.sql("UPDATE payout_accounts SET active = false WHERE id = :id").param("id", old).update();
			insertAccount(user);

			assertThatThrownBy(() -> insertAccount(user)).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("last4 is four digits and the holder name upper case")
		void shapeIsChecked() {
			assertThatThrownBy(() -> jdbc.sql("""
					INSERT INTO payout_accounts (id, user_id, bank_bin, bank_name, account_number_enc, account_last4,
					                             account_holder_name)
					VALUES (:id, :user, '970436', 'Vietcombank', '\\x00', '12a4', 'NGUYEN VAN A')""")
				.param("id", UUID.randomUUID())
				.param("user", UUID.randomUUID())
				.update()).isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> jdbc.sql("""
					INSERT INTO payout_accounts (id, user_id, bank_bin, bank_name, account_number_enc, account_last4,
					                             account_holder_name)
					VALUES (:id, :user, '970436', 'Vietcombank', '\\x00', '1234', 'Nguyen Van A')""")
				.param("id", UUID.randomUUID())
				.param("user", UUID.randomUUID())
				.update()).isInstanceOf(DataIntegrityViolationException.class);
		}

	}

	@Nested
	@DisplayName("payments")
	class Payments {

		@Test
		@DisplayName("total_amount is generated as amount + fee (500 000 + 10 000 = 510 000)")
		void totalIsGenerated() {
			UUID id = insertSafe(UUID.randomUUID(), "PENDING");

			assertThat(jdbc.sql("SELECT total_amount FROM payments WHERE id = :id")
				.param("id", id)
				.query(Long.class)
				.single()).isEqualTo(510_000L);
		}

		@Test
		@DisplayName("a status must belong to the method (tab:sm-payment)")
		void statusFollowsTheMethod() {
			assertThatThrownBy(() -> insertSafe(UUID.randomUUID(), "QR_ISSUED"))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertQr(UUID.randomUUID(), "PENDING"))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertSafe(UUID.randomUUID(), "PAID"))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("a Safe Payment needs a provider")
		void safeNeedsProvider() {
			assertThatThrownBy(() -> jdbc.sql("""
					INSERT INTO payments (id, transaction_id, payer_id, payee_id, method, status, amount, fee)
					VALUES (:id, :tx, :payer, :payee, 'SAFE_PAYMENT', 'PENDING', 500000, 10000)""")
				.param("id", UUID.randomUUID())
				.param("tx", UUID.randomUUID())
				.param("payer", UUID.randomUUID())
				.param("payee", UUID.randomUUID())
				.update()).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("at most one QR_ISSUED, PENDING or SUCCEEDED_HELD payment per transaction; a new one after "
				+ "EXPIRED (UC-PM-05 A3)")
		void oneLivePaymentPerTransaction() {
			UUID transaction = UUID.randomUUID();
			UUID first = insertSafe(transaction, "PENDING");

			assertThatThrownBy(() -> insertSafe(transaction, "PENDING"))
				.isInstanceOf(DataIntegrityViolationException.class);
			jdbc.sql("UPDATE payments SET status = 'EXPIRED' WHERE id = :id").param("id", first).update();
			insertSafe(transaction, "PENDING");
		}

		@Test
		@DisplayName("gateway_order_id and gateway_txn_id are unique")
		void gatewayIdsAreUnique() {
			UUID a = insertSafe(UUID.randomUUID(), "PENDING");
			UUID b = insertSafe(UUID.randomUUID(), "PENDING");
			jdbc.sql("UPDATE payments SET gateway_txn_id = 'T-1' WHERE id = :id").param("id", a).update();

			assertThatThrownBy(
					() -> jdbc.sql("UPDATE payments SET gateway_txn_id = 'T-1' WHERE id = :id").param("id", b).update())
				.isInstanceOf(DataIntegrityViolationException.class);
		}

	}

	@Nested
	@DisplayName("refunds and payouts")
	class RefundsAndPayouts {

		@Test
		@DisplayName("one refund and one payout per payment (FR-PM-07, FR-PM-08)")
		void onePerPayment() {
			UUID payment = insertSafe(UUID.randomUUID(), "RELEASED");
			insertPayout(payment, "PENDING", null);
			insertRefund(payment);

			assertThatThrownBy(() -> insertPayout(payment, "PENDING", null))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> insertRefund(payment)).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("a payout leaves PENDING only with a payout account (DEC-PM-6)")
		void payoutNeedsAnAccountOnceSent() {
			UUID payment = insertSafe(UUID.randomUUID(), "RELEASED");

			assertThatThrownBy(() -> insertPayout(payment, "PROCESSING", null))
				.isInstanceOf(DataIntegrityViolationException.class);
			insertPayout(payment, "PROCESSING", insertAccount(UUID.randomUUID()));
		}

	}

	@Nested
	@DisplayName("ledger_entries (FR-PM-06, BR-12)")
	class Ledger {

		@Test
		@DisplayName("a balanced journal commits")
		void balancedJournalCommits() {
			UUID payment = insertSafe(UUID.randomUUID(), "SUCCEEDED_HELD");
			UUID journal = UUID.randomUUID();

			transactionTemplate.executeWithoutResult(status -> {
				insertLine(journal, payment, "GATEWAY_CLEARING", 510_000, 0);
				insertLine(journal, payment, "ESCROW_LIABILITY", 0, 510_000);
			});

			assertThat(sumOf(journal)).isZero();
		}

		@Test
		@DisplayName("an unbalanced journal is refused at commit and nothing is stored")
		void unbalancedJournalRollsBack() {
			UUID payment = insertSafe(UUID.randomUUID(), "SUCCEEDED_HELD");
			UUID journal = UUID.randomUUID();

			assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
				insertLine(journal, payment, "GATEWAY_CLEARING", 510_000, 0);
				insertLine(journal, payment, "ESCROW_LIABILITY", 0, 500_000);
			})).isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("not balanced");
			assertThat(jdbc.sql("SELECT count(*) FROM ledger_entries WHERE journal_id = :j")
				.param("j", journal)
				.query(Long.class)
				.single()).isZero();
		}

		@Test
		@DisplayName("UPDATE and DELETE of a ledger line are refused")
		void appendOnly() {
			UUID payment = insertSafe(UUID.randomUUID(), "SUCCEEDED_HELD");
			UUID journal = UUID.randomUUID();
			transactionTemplate.executeWithoutResult(status -> {
				insertLine(journal, payment, "GATEWAY_CLEARING", 510_000, 0);
				insertLine(journal, payment, "ESCROW_LIABILITY", 0, 510_000);
			});

			assertThatThrownBy(() -> jdbc.sql("UPDATE ledger_entries SET memo = 'x' WHERE journal_id = :j")
				.param("j", journal)
				.update()).isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
			assertThatThrownBy(
					() -> jdbc.sql("DELETE FROM ledger_entries WHERE journal_id = :j").param("j", journal).update())
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("append-only");
		}

		@Test
		@DisplayName("a line is a debit or a credit, never both or neither")
		void oneSidePerLine() {
			UUID payment = insertSafe(UUID.randomUUID(), "SUCCEEDED_HELD");

			assertThatThrownBy(() -> transactionTemplate
				.executeWithoutResult(status -> insertLine(UUID.randomUUID(), payment, "GATEWAY_CLEARING", 10, 10)))
				.isInstanceOf(DataIntegrityViolationException.class);
			assertThatThrownBy(() -> transactionTemplate
				.executeWithoutResult(status -> insertLine(UUID.randomUUID(), payment, "GATEWAY_CLEARING", 0, 0)))
				.isInstanceOf(DataIntegrityViolationException.class);
		}

	}

	@Nested
	@DisplayName("payment_webhook_events (FR-PM-05, NFR-32)")
	class WebhookEvents {

		@Test
		@DisplayName("replays are stored too; only one APPLIED row per provider event (DEC-PM-4)")
		void onlyOneAppliedPerEvent() {
			String event = "VNP-" + UUID.randomUUID();
			UUID first = insertEvent(event);
			UUID replay = insertEvent(event);
			setOutcome(first, "APPLIED");
			setOutcome(replay, "DUPLICATE");
			UUID forged = insertEvent(event);

			assertThatThrownBy(() -> setOutcome(forged, "APPLIED")).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("the stored callback never changes and its outcome is written once")
		void appendOnly() {
			UUID id = insertEvent("E-" + UUID.randomUUID());

			assertThatThrownBy(() -> jdbc.sql("UPDATE payment_webhook_events SET raw_payload = 'x' WHERE id = :id")
				.param("id", id)
				.update()).isInstanceOf(DataAccessException.class);
			setOutcome(id, "REJECTED");
			assertThatThrownBy(() -> setOutcome(id, "APPLIED")).isInstanceOf(DataAccessException.class);
		}

	}

	private UUID insertAccount(UUID user) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO payout_accounts (id, user_id, bank_bin, bank_name, account_number_enc, account_last4,
				                             account_holder_name)
				VALUES (:id, :user, '970436', 'Vietcombank', '\\x00', '6789', 'NGUYEN VAN A')""")
			.param("id", id)
			.param("user", user)
			.update();
		return id;
	}

	private UUID insertSafe(UUID transaction, String status) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO payments (id, transaction_id, payer_id, payee_id, method, status, amount, fee, provider,
				                      gateway_order_id)
				VALUES (:id, :tx, :payer, :payee, 'SAFE_PAYMENT', :status, 500000, 10000, 'SANDBOX', :order)""")
			.param("id", id)
			.param("tx", transaction)
			.param("payer", UUID.randomUUID())
			.param("payee", UUID.randomUUID())
			.param("status", status)
			.param("order", id.toString().substring(0, 20))
			.update();
		return id;
	}

	private UUID insertQr(UUID transaction, String status) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO payments (id, transaction_id, payer_id, payee_id, method, status, amount, qr_payload,
				                      transfer_memo, payout_account_id)
				VALUES (:id, :tx, :payer, :payee, 'BANK_TRANSFER_QR', :status, 500000, '000201', 'HL-ABC', :account)""")
			.param("id", id)
			.param("tx", transaction)
			.param("payer", UUID.randomUUID())
			.param("payee", UUID.randomUUID())
			.param("status", status)
			.param("account", insertAccount(UUID.randomUUID()))
			.update();
		return id;
	}

	private void insertPayout(UUID payment, String status, UUID account) {
		jdbc.sql(
				"""
						INSERT INTO payouts (id, payment_id, seller_id, payout_account_id, amount, status, channel, scheduled_at)
						VALUES (:id, :payment, :seller, :account, 500000, :status, 'MANUAL_BATCH', now())""")
			.param("id", UUID.randomUUID())
			.param("payment", payment)
			.param("seller", UUID.randomUUID())
			.param("account", account)
			.param("status", status)
			.update();
	}

	private void insertRefund(UUID payment) {
		jdbc.sql("""
				INSERT INTO refunds (id, payment_id, transaction_id, amount, reason, status)
				VALUES (:id, :payment, :tx, 510000, 'TRANSACTION_CANCELLED', 'REFUND_PENDING')""")
			.param("id", UUID.randomUUID())
			.param("payment", payment)
			.param("tx", UUID.randomUUID())
			.update();
	}

	private void insertLine(UUID journal, UUID payment, String account, long debit, long credit) {
		jdbc.sql("""
				INSERT INTO ledger_entries (journal_id, journal_type, account_code, payment_id, transaction_id, debit,
				                            credit)
				VALUES (:journal, 'CAPTURE', :account, :payment, :tx, :debit, :credit)""")
			.param("journal", journal)
			.param("account", account)
			.param("payment", payment)
			.param("tx", UUID.randomUUID())
			.param("debit", debit)
			.param("credit", credit)
			.update();
	}

	private long sumOf(UUID journal) {
		return jdbc.sql("SELECT sum(debit) - sum(credit) FROM ledger_entries WHERE journal_id = :j")
			.param("j", journal)
			.query(Long.class)
			.single();
	}

	private UUID insertEvent(String gatewayEventId) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO payment_webhook_events (id, provider, gateway_event_id, event_type, raw_payload,
				                                    signature_valid, received_at)
				VALUES (:id, 'VNPAY', :event, 'PAYMENT_SUCCESS', 'vnp_Amount=51000000', true, :at)""")
			.param("id", id)
			.param("event", gatewayEventId)
			.param("at", Timestamp.from(Instant.now()))
			.update();
		return id;
	}

	private void setOutcome(UUID id, String result) {
		jdbc.sql("""
				UPDATE payment_webhook_events SET processing_result = :result, processed_at = now()
				WHERE id = :id""").param("id", id).param("result", result).update();
	}

}

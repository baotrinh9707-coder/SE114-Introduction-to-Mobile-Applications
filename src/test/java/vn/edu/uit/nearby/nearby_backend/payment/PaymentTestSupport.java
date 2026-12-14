package vn.edu.uit.nearby.nearby_backend.payment;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.identity.domain.PhoneNumber;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.payment.application.PayoutAccountKey;
import vn.edu.uit.nearby.nearby_backend.payment.application.gateway.PaymentGateway.CallbackRequest;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.AccountNumber;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.Bank;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.HolderName;
import vn.edu.uit.nearby.nearby_backend.payment.domain.account.PayoutAccount;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutAccountRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.gateway.SandboxPaymentGateway;

/**
 * Transaction rows, payout accounts, users and signed SANDBOX callbacks for the payment
 * integration tests. Transactions are inserted as rows: Payment only reads them through
 * Transaction's facades, so how they became ACCEPTED does not matter here.
 */
public abstract class PaymentTestSupport {

	public static final long PRICE = 500_000;

	public static final String PASSWORD = "Secret123";

	public static final String ACCOUNT_NUMBER = "0123456789";

	private static final AtomicInteger PHONE_SUFFIX = new AtomicInteger((int) (System.nanoTime() % 5_000_000));

	@Autowired
	protected JdbcClient jdbc;

	@Autowired
	protected SandboxPaymentGateway sandbox;

	@Autowired
	protected PayoutAccountRepository payoutAccounts;

	@Autowired
	protected PayoutAccountKey key;

	@Autowired
	protected UserRepository users;

	@Autowired
	protected PasswordEncoder passwordEncoder;

	@Autowired
	protected ApplicationEventPublisher publisher;

	@Autowired
	protected TransactionTemplate transactionTemplate;

	/**
	 * Publishes an event the way its module does, inside a database transaction; the
	 * payment listeners receive it after the commit, asynchronously.
	 */
	protected void deliver(Object event) {
		transactionTemplate.executeWithoutResult(status -> publisher.publishEvent(event));
	}

	@BeforeEach
	void resetSandbox() {
		sandbox.reset();
	}

	protected UUID acceptedTransaction(UUID buyer, UUID seller, long price) {
		return transaction(buyer, seller, price, "ACCEPTED", "CASH");
	}

	protected UUID transaction(UUID buyer, UUID seller, long price, String status, String method) {
		UUID id = UUID.randomUUID();
		jdbc.sql(
				"""
						INSERT INTO transactions (id, listing_id, buyer_id, seller_id, origin, status, list_price, current_price,
						                          payment_method, accepted_at)
						VALUES (:id, :listing, :buyer, :seller, 'OFFER', :status, :price, :price, :method, now())""")
			.param("id", id)
			.param("listing", UUID.randomUUID())
			.param("buyer", buyer)
			.param("seller", seller)
			.param("status", status)
			.param("price", price)
			.param("method", method)
			.update();
		return id;
	}

	protected void setTransaction(UUID transactionId, String status, boolean onHold) {
		jdbc.sql("""
				UPDATE transactions SET status = :status, on_hold = :hold,
				       hold_started_at = CASE WHEN :hold THEN now() END,
				       cancel_reason_code = CASE WHEN :status = 'CANCELLED' THEN 'OTHER' END
				WHERE id = :id""").param("id", transactionId).param("status", status).param("hold", onHold).update();
	}

	protected void chooseMethod(UUID transactionId, String method) {
		jdbc.sql("UPDATE transactions SET payment_method = :method WHERE id = :id")
			.param("id", transactionId)
			.param("method", method)
			.update();
	}

	protected long transactionVersion(UUID transactionId) {
		return jdbc.sql("SELECT version FROM transactions WHERE id = :id")
			.param("id", transactionId)
			.query(Long.class)
			.single();
	}

	protected String transactionPaymentStatus(UUID transactionId) {
		return jdbc.sql("SELECT payment_status FROM transactions WHERE id = :id")
			.param("id", transactionId)
			.query(String.class)
			.single();
	}

	protected PayoutAccount payoutAccount(UUID seller, Duration lock) {
		return payoutAccounts.saveAndFlush(PayoutAccount.open(seller,
				new Bank("970436", "VCB", "Vietcombank", "Ngân hàng TMCP Ngoại Thương Việt Nam"),
				AccountNumber.of(ACCOUNT_NUMBER), HolderName.of("Nguyen Van A"), key.requireCipher(), lock,
				Instant.now()));
	}

	protected User registeredUser() {
		return users.save(User.register(
				PhoneNumber.of("+8488" + String.format("%07d", PHONE_SUFFIX.incrementAndGet() % 10_000_000)),
				passwordEncoder.encode(PASSWORD), "Người bán", Instant.now()));
	}

	protected String paymentStatus(UUID paymentId) {
		return jdbc.sql("SELECT status FROM payments WHERE id = :id")
			.param("id", paymentId)
			.query(String.class)
			.single();
	}

	protected String gatewayOrderId(UUID paymentId) {
		return jdbc.sql("SELECT gateway_order_id FROM payments WHERE id = :id")
			.param("id", paymentId)
			.query(String.class)
			.single();
	}

	protected long journals(UUID paymentId, String type) {
		return jdbc
			.sql("""
					SELECT count(DISTINCT journal_id) FROM ledger_entries WHERE payment_id = :id AND journal_type = :type""")
			.param("id", paymentId)
			.param("type", type)
			.query(Long.class)
			.single();
	}

	/**
	 * Debit minus credit of one account for one payment.
	 */
	protected long balance(UUID paymentId, String account) {
		return jdbc.sql("""
				SELECT coalesce(sum(debit) - sum(credit), 0) FROM ledger_entries
				WHERE payment_id = :id AND account_code = :account""")
			.param("id", paymentId)
			.param("account", account)
			.query(Long.class)
			.single();
	}

	/**
	 * NFR-27: every journal of the payment balances.
	 */
	protected long unbalancedJournals(UUID paymentId) {
		return jdbc.sql("""
				SELECT count(*) FROM (SELECT journal_id FROM ledger_entries WHERE payment_id = :id
				                      GROUP BY journal_id HAVING sum(debit) <> sum(credit)) unbalanced""")
			.param("id", paymentId)
			.query(Long.class)
			.single();
	}

	protected long webhookRows(String orderOrEvent, String result) {
		return jdbc.sql("""
				SELECT count(*) FROM payment_webhook_events
				WHERE raw_payload LIKE :pattern AND processing_result = :result""")
			.param("pattern", "%" + orderOrEvent + "%")
			.param("result", result)
			.query(Long.class)
			.single();
	}

	protected String sandboxBody(String orderId, String transactionNo, long amount, String status) {
		return "{\"orderId\":\"" + orderId + "\",\"transactionNo\":\"" + transactionNo + "\",\"amount\":" + amount
				+ ",\"status\":\"" + status + "\"}";
	}

	protected CallbackRequest signedSandboxCallback(String body) {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		return new CallbackRequest("POST", null, bytes,
				Map.of(SandboxPaymentGateway.SIGNATURE_HEADER, sandbox.sign(bytes)), "127.0.0.1", Instant.now());
	}

	protected CallbackRequest forgedSandboxCallback(String body) {
		return new CallbackRequest("POST", null, body.getBytes(StandardCharsets.UTF_8),
				Map.of(SandboxPaymentGateway.SIGNATURE_HEADER, "00".repeat(32)), "127.0.0.1", Instant.now());
	}

}

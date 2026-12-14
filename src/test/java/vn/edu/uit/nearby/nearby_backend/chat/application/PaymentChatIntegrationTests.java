package vn.edu.uit.nearby.nearby_backend.chat.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import vn.edu.uit.nearby.nearby_backend.payment.PaymentSucceeded;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentTestSupport;
import vn.edu.uit.nearby.nearby_backend.payment.PayoutAccountRequired;
import vn.edu.uit.nearby.nearby_backend.payment.PayoutPaid;
import vn.edu.uit.nearby.nearby_backend.payment.RefundCompleted;
import vn.edu.uit.nearby.nearby_backend.payment.TransferConfirmed;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * FR-CH-08 and FR-NT-01 for payment events (register rows CH-W1 payment part, NT-W2): one
 * system message in the trade conversation and one notification per recipient and event,
 * also when the event is delivered again from the outbox.
 */
@IntegrationTest
class PaymentChatIntegrationTests extends PaymentTestSupport {

	private static final Duration WAIT = Duration.ofSeconds(10);

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	@Test
	@DisplayName("CH-W1 + NT-W2: a held Safe Payment posts PAYMENT_HELD once and tells both parties once, "
			+ "even when the event comes twice")
	void paymentHeld() {
		UUID listing = listing(seller);
		UUID transaction = transactionOn(listing, buyer, seller);
		PaymentSucceeded event = new PaymentSucceeded(UUID.randomUUID(), transaction, buyer, seller, PRICE, 10_000,
				"SANDBOX", Instant.parse("2026-12-01T03:00:00Z"));

		deliver(event);
		deliver(event);

		await().atMost(WAIT).untilAsserted(() -> {
			assertThat(systemKinds(listing)).containsExactly("PAYMENT_HELD");
			assertThat(notifications(buyer)).containsExactly("PAYMENT_SUCCEEDED");
			assertThat(notifications(seller)).containsExactly("PAYMENT_SUCCEEDED");
		});
		assertThat(systemText(listing)).contains("510.000").contains("đang giữ hộ");
		assertThat(notificationBody(seller)).contains("510.000").contains("Xe đạp");
	}

	@Test
	@DisplayName("CH-W1: the seller's VietQR confirmation posts TRANSFER_CONFIRMED")
	void transferConfirmed() {
		UUID listing = listing(seller);
		UUID transaction = transactionOn(listing, buyer, seller);

		deliver(new TransferConfirmed(UUID.randomUUID(), transaction, buyer, seller, PRICE, Instant.now()));

		await().atMost(WAIT)
			.untilAsserted(() -> assertThat(systemKinds(listing)).containsExactly("TRANSFER_CONFIRMED"));
		assertThat(systemText(listing)).contains("Người bán xác nhận đã nhận tiền");
	}

	@Test
	@DisplayName("CH-W1 + NT-W2 (FR-PM-08 acceptance): a completed refund posts PAYMENT_REFUNDED and tells the buyer")
	void refunded() {
		UUID listing = listing(seller);
		UUID transaction = transactionOn(listing, buyer, seller);

		deliver(new RefundCompleted(UUID.randomUUID(), UUID.randomUUID(), transaction, buyer, seller, 510_000,
				"TRANSACTION_CANCELLED", Instant.now()));

		await().atMost(WAIT).untilAsserted(() -> {
			assertThat(systemKinds(listing)).containsExactly("PAYMENT_REFUNDED");
			assertThat(notifications(buyer)).containsExactly("PAYMENT_REFUNDED");
		});
		assertThat(notifications(seller)).isEmpty();
	}

	@Test
	@DisplayName("NT-W2: a paid payout and a missing payout account are told to the seller")
	void payouts() {
		UUID listing = listing(seller);
		UUID transaction = transactionOn(listing, buyer, seller);

		deliver(new PayoutAccountRequired(UUID.randomUUID(), transaction, seller, PRICE, Instant.now()));
		deliver(new PayoutPaid(UUID.randomUUID(), UUID.randomUUID(), transaction, seller, PRICE, Instant.now()));

		await().atMost(WAIT)
			.untilAsserted(() -> assertThat(notifications(seller)).containsExactlyInAnyOrder("PAYOUT_ACCOUNT_REQUIRED",
					"PAYOUT_SENT"));
		assertThat(notifications(buyer)).isEmpty();
	}

	private UUID listing(UUID sellerId) {
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO listings (id, seller_id, category_id, area_id, title, condition, price, accept_offers,
				                      status, exact_location, public_location)
				VALUES (:id, :seller, (SELECT id FROM categories WHERE code = 'OTHER'), :area, 'Xe đạp', 'USED',
				        500000, true, 'ACTIVE', ST_GeogFromText('POINT(106.7009 10.7769)'),
				        ST_GeogFromText('POINT(106.7009 10.7769)'))""")
			.param("id", id)
			.param("seller", sellerId)
			.param("area", UUID.randomUUID())
			.update();
		return id;
	}

	private UUID transactionOn(UUID listing, UUID buyerId, UUID sellerId) {
		UUID id = acceptedTransaction(buyerId, sellerId, PRICE);
		jdbc.sql("UPDATE transactions SET listing_id = :l WHERE id = :id").param("l", listing).param("id", id).update();
		return id;
	}

	private List<String> systemKinds(UUID listingId) {
		return jdbc.sql("""
				SELECT m.payload ->> 'kind' FROM messages m JOIN conversations c ON c.id = m.conversation_id
				WHERE c.listing_id = :l AND m.type = 'SYSTEM' ORDER BY m.id""")
			.param("l", listingId)
			.query(String.class)
			.list();
	}

	private String systemText(UUID listingId) {
		return jdbc
			.sql("""
					SELECT coalesce(m.body, '') || ' ' || coalesce(m.payload::text, '') FROM messages m JOIN conversations c ON c.id = m.conversation_id
					WHERE c.listing_id = :l AND m.type = 'SYSTEM' ORDER BY m.id LIMIT 1""")
			.param("l", listingId)
			.query(String.class)
			.single();
	}

	private List<String> notifications(UUID recipient) {
		return jdbc.sql("SELECT type FROM notifications WHERE recipient_id = :r ORDER BY created_at")
			.param("r", recipient)
			.query(String.class)
			.list();
	}

	private String notificationBody(UUID recipient) {
		return jdbc.sql("SELECT body FROM notifications WHERE recipient_id = :r LIMIT 1")
			.param("r", recipient)
			.query(String.class)
			.single();
	}

}

package vn.edu.uit.nearby.nearby_backend.chat.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferCreated;
import vn.edu.uit.nearby.nearby_backend.transaction.application.CompletionService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.DealService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.OfferService;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TradeTestSupport;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;

/**
 * FR-CH-08 and FR-NT-01 for trade events (registers CH-W1, CH-W5, NT-W1): real trade
 * commands, the outbox and the chat listeners. One system message per transition; one
 * notification per recipient and event, also when the event is delivered again.
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
class TradeChatIntegrationTests extends TradeTestSupport {

	private static final Duration WAIT = Duration.ofSeconds(10);

	@Autowired
	OfferService offers;

	@Autowired
	DealService deals;

	@Autowired
	CompletionService completion;

	@Autowired
	ApplicationEventPublisher publisher;

	@Autowired
	TransactionTemplate transactionTemplate;

	private final UUID seller = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Test
	@DisplayName("CH-W5 + NT-W1: an offer opens the conversation with OFFER_CREATED and tells the seller")
	void offerOpensTheConversation() {
		UUID listing = activeListing(seller);

		Transaction offer = offers.offer(buyer, listing, 450_000, null, null);

		await().atMost(WAIT).untilAsserted(() -> assertThat(systemKinds(listing)).containsExactly("OFFER_CREATED"));
		await().atMost(WAIT).untilAsserted(() -> assertThat(notifications(seller)).containsExactly("OFFER_RECEIVED"));
		assertThat(jdbc
			.sql("SELECT body FROM messages m JOIN conversations c ON c.id = m.conversation_id "
					+ "WHERE c.listing_id = :l AND m.type = 'SYSTEM'")
			.param("l", listing)
			.query(String.class)
			.single()).contains("450.000");
		assertThat(jdbc.sql("SELECT deep_link FROM notifications WHERE recipient_id = :r")
			.param("r", seller)
			.query(String.class)
			.single()).endsWith(offer.getId().toString());
	}

	@Test
	@DisplayName("FR-CH-08: accept, handover, receipt that completes: four messages, no separate receipt message; "
			+ "completion invites both to review (NT-W3)")
	void completionPostsOneMessagePerTransition() {
		UUID listing = activeListing(seller);
		Transaction offer = offers.offer(buyer, listing, 450_000, null, null);
		offers.accept(seller, offer.getId(), null, null);
		completion.confirm(seller, TradeRole.SELLER, offer.getId(), null, null);
		completion.confirm(buyer, TradeRole.BUYER, offer.getId(), null, null);

		await().atMost(WAIT)
			.untilAsserted(() -> assertThat(systemKinds(listing)).containsExactly("OFFER_CREATED",
					"TRANSACTION_ACCEPTED", "HANDOVER_CONFIRMED", "TRANSACTION_COMPLETED"));
		await().atMost(WAIT)
			.untilAsserted(() -> assertThat(notifications(buyer)).containsExactlyInAnyOrder("OFFER_ACCEPTED",
					"HANDOVER_CONFIRMED", "TRANSACTION_COMPLETED", "REVIEW_INVITE"));
		await().atMost(WAIT)
			.untilAsserted(() -> assertThat(notifications(seller)).containsExactlyInAnyOrder("OFFER_RECEIVED",
					"TRANSACTION_COMPLETED", "REVIEW_INVITE"));
	}

	@Test
	@DisplayName("a marked sale then denied: SALE_MARKED and SALE_DENIED only; the seller learns of the denial")
	void markedSaleDenied() {
		UUID listing = activeListing(seller);
		jdbc.sql("""
				INSERT INTO conversations (id, listing_id, buyer_id, seller_id) VALUES (:id, :l, :b, :s)""")
			.param("id", UUID.randomUUID())
			.param("l", listing)
			.param("b", buyer)
			.param("s", seller)
			.update();

		Transaction sale = deals.markSold(seller, listing, buyer, null, null);
		deals.denySale(buyer, sale.getId(), null, null);

		await().atMost(WAIT)
			.untilAsserted(() -> assertThat(systemKinds(listing)).containsExactly("SALE_MARKED", "SALE_DENIED"));
		await().atMost(WAIT).untilAsserted(() -> assertThat(notifications(seller)).containsExactly("SALE_DENIED"));
		await().atMost(WAIT).untilAsserted(() -> assertThat(notifications(buyer)).containsExactly("SALE_MARKED"));
	}

	@Test
	@DisplayName("FR-NT-04 / FR-CH-08: the same event delivered twice posts and notifies once")
	void replayChangesNothing() {
		UUID listing = activeListing(seller);
		Transaction offer = offers.offer(buyer, listing, 1_000, null, null);
		await().atMost(WAIT).untilAsserted(() -> assertThat(systemKinds(listing)).hasSize(1));
		OfferCreated again = new OfferCreated(offer.getId(), listing, buyer, seller, 1_000, offer.getExpiresAt(),
				offer.getCreatedAt());

		transactionTemplate.executeWithoutResult(tx -> publisher.publishEvent(again));
		transactionTemplate.executeWithoutResult(tx -> publisher.publishEvent(again));

		await().during(Duration.ofSeconds(2)).atMost(WAIT).untilAsserted(() -> {
			assertThat(systemKinds(listing)).containsExactly("OFFER_CREATED");
			assertThat(notifications(seller)).containsExactly("OFFER_RECEIVED");
		});
	}

	private List<String> systemKinds(UUID listingId) {
		return jdbc.sql("""
				SELECT m.payload ->> 'kind' FROM messages m JOIN conversations c ON c.id = m.conversation_id
				WHERE c.listing_id = :l AND m.type = 'SYSTEM' ORDER BY m.id""")
			.param("l", listingId)
			.query(String.class)
			.list();
	}

	private List<String> notifications(UUID recipient) {
		return jdbc.sql("SELECT type FROM notifications WHERE recipient_id = :r ORDER BY created_at")
			.param("r", recipient)
			.query(String.class)
			.list();
	}

}

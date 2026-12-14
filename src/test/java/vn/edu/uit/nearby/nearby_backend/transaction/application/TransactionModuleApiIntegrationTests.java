package vn.edu.uit.nearby.nearby_backend.transaction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionFlowIntegrationTests.assertCode;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import vn.edu.uit.nearby.nearby_backend.areaverification.AreaRemovalBlocker;
import vn.edu.uit.nearby.nearby_backend.identity.AccountDeletionBlocker;
import vn.edu.uit.nearby.nearby_backend.listing.OpenOfferCounts;
import vn.edu.uit.nearby.nearby_backend.listing.OpenTransactionCheck;
import vn.edu.uit.nearby.nearby_backend.listing.SellerTradeHistory;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.CompletedCounts;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionHold;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionPaymentStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;

/**
 * The SPIs other modules defined and the facades they call, through the bean lists those
 * modules inject (registers LS-W1, LS-W2, LS-W6, AR-W1, ID-W3, TX-W1..W3, D1).
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
class TransactionModuleApiIntegrationTests extends TradeTestSupport {

	@Autowired
	List<OpenTransactionCheck> openTransactionChecks;

	@Autowired
	List<SellerTradeHistory> tradeHistories;

	@Autowired
	List<OpenOfferCounts> offerCounts;

	@Autowired
	List<AreaRemovalBlocker> areaBlockers;

	@Autowired
	List<AccountDeletionBlocker> deletionBlockers;

	@Autowired
	TransactionLookup lookup;

	@Autowired
	TransactionHold hold;

	@Autowired
	TransactionPaymentStatus paymentStatus;

	@Autowired
	OfferService offers;

	@Autowired
	CompletionService completion;

	@Autowired
	TradeJobs jobs;

	private final UUID seller = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Test
	@DisplayName("LS-W2: a listing with an OFFERED or ACCEPTED transaction reports it; none once it ended")
	void openTransactionCheck() {
		UUID listing = activeListing(seller);
		Transaction offer = offers.offer(buyer, listing, 1_000, null, null);

		assertThat(openTransactionChecks).flatExtracting(check -> check.findOpenTransaction(listing).stream().toList())
			.containsExactly(offer.getId());
		offers.withdraw(buyer, offer.getId(), null, null);
		assertThat(openTransactionChecks).allMatch(check -> check.findOpenTransaction(listing).isEmpty());
	}

	@Test
	@DisplayName("LS-W1: the seller's first COMPLETED sale lifts the daily posting limit")
	void sellerTradeHistory() {
		Transaction accepted = acceptedOffer();
		assertThat(tradeHistories).noneMatch(history -> history.hasCompletedTransaction(seller));

		completion.confirm(seller, TradeRole.SELLER, accepted.getId(), null, null);
		completion.confirm(buyer, TradeRole.BUYER, accepted.getId(), null, null);

		assertThat(tradeHistories).anyMatch(history -> history.hasCompletedTransaction(seller));
		assertThat(tradeHistories).noneMatch(history -> history.hasCompletedTransaction(buyer));
	}

	@Test
	@DisplayName("LS-W6: OFFERED transactions are counted per listing")
	void openOfferCounts() {
		UUID listing = activeListing(seller);
		UUID quiet = activeListing(seller);
		offers.offer(buyer, listing, 1_000, null, null);
		offers.offer(UUID.randomUUID(), listing, 2_000, null, null);

		assertThat(offerCounts).singleElement()
			.satisfies(counts -> assertThat(counts.countOpenOffers(List.of(listing, quiet))).containsEntry(listing, 2)
				.doesNotContainKey(quiet));
		assertThat(offerCounts.getFirst().countOpenOffers(List.of())).isEmpty();
	}

	@Test
	@DisplayName("AR-W1: only the seller's listings of that area with an open transaction block its removal")
	void areaRemovalBlocker() {
		UUID listing = activeListing(seller);
		UUID area = jdbc.sql("SELECT area_id FROM listings WHERE id = :id")
			.param("id", listing)
			.query(UUID.class)
			.single();
		offers.offer(buyer, listing, 1_000, null, null);

		assertThat(areaBlockers).flatExtracting(blocker -> blocker.listingsWithOpenTransactions(seller, area))
			.containsExactly(listing);
		assertThat(areaBlockers)
			.allMatch(blocker -> blocker.listingsWithOpenTransactions(seller, UUID.randomUUID()).isEmpty());
		assertThat(areaBlockers).allMatch(blocker -> blocker.listingsWithOpenTransactions(buyer, area).isEmpty());
	}

	@Test
	@DisplayName("ID-W3: open offers and ACCEPTED transactions, as buyer or seller, block account deletion")
	void accountDeletionBlocker() {
		Transaction accepted = acceptedOffer();
		offers.offer(buyer, activeListing(UUID.randomUUID()), 1_000, null, null);

		assertThat(deletionBlockers).flatExtracting(blocker -> blocker.pendingObligations(buyer))
			.containsExactly("OPEN_OFFERS", "ACCEPTED_TRANSACTIONS");
		assertThat(deletionBlockers).flatExtracting(blocker -> blocker.pendingObligations(seller))
			.containsExactly("ACCEPTED_TRANSACTIONS");
		assertThat(deletionBlockers).flatExtracting(blocker -> blocker.pendingObligations(UUID.randomUUID())).isEmpty();
		assertThat(accepted).isNotNull();
	}

	@Test
	@DisplayName("TransactionLookup: snapshot for parties and prices; completed count for profiles")
	void lookup() {
		Transaction accepted = acceptedOffer();

		TransactionSnapshot snapshot = lookup.find(accepted.getId()).orElseThrow();

		assertThat(snapshot.status()).isEqualTo(TransactionSnapshot.ACCEPTED);
		assertThat(snapshot.price()).isEqualTo(450_000);
		assertThat(snapshot.listPrice()).isEqualTo(PRICE);
		assertThat(snapshot.isParty(buyer)).isTrue();
		assertThat(snapshot.isParty(UUID.randomUUID())).isFalse();
		assertThat(snapshot.paymentStatus()).isEqualTo("NONE");
		assertThat(lookup.find(UUID.randomUUID())).isEmpty();
		assertThat(lookup.completedCount(buyer)).isZero();
	}

	@Test
	@DisplayName("TX-W1/W2: a hold stops the expiry; the resume moves the deadline; both are idempotent")
	void holdAndResume() {
		Transaction accepted = acceptedOffer();
		UUID moderator = UUID.randomUUID();

		holdTwice(accepted.getId(), moderator);
		jobs.expireAt(accepted.getAcceptedAt().plus(Duration.ofDays(8)));
		assertThat(transactionStatus(accepted.getId())).isEqualTo("ACCEPTED");
		assertThat(lookup.find(accepted.getId()).orElseThrow().onHold()).isTrue();

		hold.resume(accepted.getId(), moderator, "DISPUTE_REJECTED");
		hold.resume(accepted.getId(), moderator, "DISPUTE_REJECTED");

		assertThat(lookup.find(accepted.getId()).orElseThrow().onHold()).isFalse();
		assertThat(historyRows(accepted.getId(), "HOLD")).isOne();
		assertThat(historyRows(accepted.getId(), "RESUME")).isOne();
		assertCode(() -> hold.hold(offers.offer(buyer, activeListing(seller), 1_000, null, null).getId(), moderator,
				"ITEM_PROBLEM"), "TRANSACTION_NOT_ACCEPTED");
	}

	@Test
	@DisplayName("D1: Payment keeps its state copy on the transaction; an unknown value is refused")
	void paymentStatusCopy() {
		Transaction accepted = acceptedOffer();

		paymentStatus.record(accepted.getId(), "SUCCEEDED_HELD");

		assertThat(lookup.find(accepted.getId()).orElseThrow().paymentStatus()).isEqualTo("SUCCEEDED_HELD");
		assertThatThrownBy(() -> paymentStatus.record(accepted.getId(), "PAID"))
			.isInstanceOf(IllegalArgumentException.class);
		assertCode(() -> paymentStatus.record(UUID.randomUUID(), "NONE"), "TRANSACTION_NOT_FOUND");
	}

	@Test
	@DisplayName("Reputation D4: a COMPLETED snapshot carries completedAt and autoConfirmed; counts per role")
	void completionFactsForReputation() {
		Transaction accepted = acceptedOffer();
		assertThat(lookup.find(accepted.getId()).orElseThrow().completedAt()).isNull();

		completion.confirm(seller, TradeRole.SELLER, accepted.getId(), null, null);
		completion.confirm(buyer, TradeRole.BUYER, accepted.getId(), null, null);

		TransactionSnapshot completed = lookup.find(accepted.getId()).orElseThrow();
		assertThat(completed.isCompleted()).isTrue();
		assertThat(completed.completedAt()).isNotNull();
		assertThat(completed.autoConfirmed()).isFalse();
		assertThat(lookup.completedCounts(buyer)).isEqualTo(new CompletedCounts(1, 0));
		assertThat(lookup.completedCounts(seller)).isEqualTo(new CompletedCounts(0, 1));
		assertThat(lookup.completedCounts(seller).total()).isEqualTo(lookup.completedCount(seller));
	}

	private void holdTwice(UUID transactionId, UUID moderator) {
		hold.hold(transactionId, moderator, "ITEM_PROBLEM");
		hold.hold(transactionId, moderator, "ITEM_PROBLEM");
	}

	private Transaction acceptedOffer() {
		UUID listing = activeListing(seller);
		Transaction offer = offers.offer(buyer, listing, 450_000, null, null);
		return offers.accept(seller, offer.getId(), null, null);
	}

}

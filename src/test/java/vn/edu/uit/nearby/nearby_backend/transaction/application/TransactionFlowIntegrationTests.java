package vn.edu.uit.nearby.nearby_backend.transaction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.listing.ListingStatusChanged;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.LateCancellationRecorded;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferCreated;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferRejected;
import vn.edu.uit.nearby.nearby_backend.transaction.SaleDenied;
import vn.edu.uit.nearby.nearby_backend.transaction.SaleMarked;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionAccepted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment.MeetingPlan;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.CancelReason;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;

/**
 * UC-TX-01..09 and UC-LS-05 through the application services on PostgreSQL, with real
 * listing rows moved by the real {@code ListingReservations}.
 */
@IntegrationTest
@RecordApplicationEvents
@Import(TransactionUpstreamFacades.class)
class TransactionFlowIntegrationTests extends TradeTestSupport {

	@Autowired
	OfferService offers;

	@Autowired
	DealService deals;

	@Autowired
	CompletionService completion;

	@Autowired
	AppointmentService appointments;

	@Autowired
	TransactionQueries queries;

	@Autowired
	TradeListeners listeners;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Autowired
	ApplicationEvents events;

	private final UUID seller = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Nested
	@DisplayName("UC-TX-01 offer")
	class Offer {

		@Test
		@DisplayName("an OFFERED transaction, its history row and OfferCreated")
		void offer() {
			UUID listing = activeListing(seller);

			Transaction offer = offers.offer(buyer, listing, 450_000, "Còn không?", UUID.randomUUID());

			assertThat(transactionStatus(offer.getId())).isEqualTo("OFFERED");
			assertThat(historyRows(offer.getId(), "OFFER")).isOne();
			assertThat(events.stream(OfferCreated.class).filter(e -> e.transactionId().equals(offer.getId())))
				.singleElement()
				.satisfies(e -> assertThat(e.price()).isEqualTo(450_000));
		}

		@Test
		@DisplayName("FR-TX-01: a second open offer on the listing is 409 OFFER_ALREADY_OPEN with a link")
		void secondOpenOffer() {
			UUID listing = activeListing(seller);
			Transaction first = offers.offer(buyer, listing, 450_000, null, null);

			assertCode(() -> offers.offer(buyer, listing, 460_000, null, null), "OFFER_ALREADY_OPEN");
			assertThatThrownBy(() -> offers.offer(buyer, listing, 460_000, null, null))
				.extracting(ex -> ((BusinessException) ex).getProperties().get("transactionId"))
				.isEqualTo(first.getId());
		}

		@Test
		@DisplayName("FR-TX-01 exceptions: own listing, listing not ACTIVE, area expired, blocked, bad price")
		void refusals() {
			UUID listing = activeListing(seller);
			UUID fixedPrice = listing(seller, PRICE, false);

			assertCode(() -> offers.offer(seller, listing, 1, null, null), "SELF_ACTION_NOT_ALLOWED");
			assertCode(() -> offers.offer(buyer, fixedPrice, 400_000, null, null), "INVALID_OFFER_PRICE");
			when(blocks.isBlockedEitherWay(buyer, seller)).thenReturn(true);
			assertCode(() -> offers.offer(buyer, listing, 1, null, null), "CONTACT_NOT_ALLOWED");
			when(range.allowsNewContacts(any())).thenReturn(false);
			assertCode(() -> offers.offer(UUID.randomUUID(), listing, 1, null, null), "LISTING_AREA_EXPIRED");
			jdbc.sql("UPDATE listings SET status = 'HIDDEN', hidden_reason = 'OWNER' WHERE id = :id")
				.param("id", listing)
				.update();
			assertCode(() -> offers.offer(UUID.randomUUID(), listing, 1, null, null), "LISTING_NOT_AVAILABLE");
			assertCode(() -> offers.offer(buyer, UUID.randomUUID(), 1, null, null), "LISTING_NOT_FOUND");
		}

	}

	@Nested
	@DisplayName("UC-TX-03 respond, UC-TX-04 withdraw")
	class Respond {

		@Test
		@DisplayName("accept: listing RESERVED for it, the other offers REJECTED, TransactionAccepted")
		void accept() {
			UUID listing = activeListing(seller);
			Transaction mine = offers.offer(buyer, listing, 450_000, null, null);
			Transaction other = offers.offer(UUID.randomUUID(), listing, 470_000, null, null);

			Transaction accepted = offers.accept(seller, mine.getId(), mine.getVersion(), UUID.randomUUID());

			assertThat(transactionStatus(accepted.getId())).isEqualTo("ACCEPTED");
			assertThat(listingStatus(listing)).isEqualTo("RESERVED");
			assertThat(reservedBy(listing)).isEqualTo(mine.getId());
			assertThat(transactionStatus(other.getId())).isEqualTo("REJECTED");
			assertThat(events.stream(OfferRejected.class).filter(e -> e.transactionId().equals(other.getId())))
				.singleElement()
				.satisfies(e -> assertThat(e.cause()).isEqualTo("LISTING_TAKEN"));
			assertThat(events.stream(TransactionAccepted.class).filter(e -> e.transactionId().equals(mine.getId())))
				.hasSize(1);
		}

		@Test
		@DisplayName("FR-TX-13: a stale version is 409 VERSION_CONFLICT and nothing changes")
		void staleVersion() {
			UUID listing = activeListing(seller);
			Transaction offer = offers.offer(buyer, listing, 450_000, null, null);

			assertCode(() -> offers.accept(seller, offer.getId(), offer.getVersion() + 1, null), "VERSION_CONFLICT");
			assertThat(transactionStatus(offer.getId())).isEqualTo("OFFERED");
			assertThat(listingStatus(listing)).isEqualTo("ACTIVE");
		}

		@Test
		@DisplayName("FR-TX-06: 20 parallel accepts on one listing give one ACCEPTED; the others are LISTING_ALREADY_RESERVED")
		void parallelAccepts() throws Exception {
			UUID listing = activeListing(seller);
			List<Transaction> open = new ArrayList<>();
			for (int i = 0; i < 20; i++) {
				open.add(offers.offer(UUID.randomUUID(), listing, 400_000 + i, null, null));
			}
			CountDownLatch start = new CountDownLatch(1);
			ExecutorService pool = Executors.newFixedThreadPool(20);
			try {
				List<Future<String>> results = new ArrayList<>();
				for (Transaction offer : open) {
					results.add(pool.submit(() -> {
						start.await();
						try {
							offers.accept(seller, offer.getId(), null, null);
							return "OK";
						}
						catch (BusinessException ex) {
							return ex.getCode();
						}
					}));
				}
				start.countDown();
				List<String> outcomes = new ArrayList<>();
				for (Future<String> result : results) {
					outcomes.add(result.get(60, TimeUnit.SECONDS));
				}

				assertThat(outcomes).filteredOn("OK"::equals).hasSize(1);
				assertThat(outcomes).filteredOn(code -> !"OK".equals(code))
					.allMatch(
							code -> code.equals("LISTING_ALREADY_RESERVED") || code.equals("TRANSACTION_NOT_OFFERED"));
				assertThat(jdbc.sql("SELECT count(*) FROM transactions WHERE listing_id = :l AND status = 'ACCEPTED'")
					.param("l", listing)
					.query(Long.class)
					.single()).isOne();
				assertThat(listingStatus(listing)).isEqualTo("RESERVED");
			}
			finally {
				pool.shutdownNow();
			}
		}

		@Test
		void rejectAndWithdraw() {
			UUID listing = activeListing(seller);
			Transaction rejected = offers.offer(buyer, listing, 450_000, null, null);
			offers.reject(seller, rejected.getId(), null, "Đã bán cho người quen", null);
			Transaction withdrawn = offers.offer(buyer, listing, 460_000, null, null);
			offers.withdraw(buyer, withdrawn.getId(), null, null);

			assertThat(transactionStatus(rejected.getId())).isEqualTo("REJECTED");
			assertThat(transactionStatus(withdrawn.getId())).isEqualTo("WITHDRAWN");
			assertThat(listingStatus(listing)).isEqualTo("ACTIVE");
			assertCode(() -> offers.accept(seller, withdrawn.getId(), null, null), "TRANSACTION_NOT_OFFERED");
		}

		@Test
		@DisplayName("FR-TX-13: a transition rolled back by a failure leaves no state change and no history row")
		void interruptedTransition() {
			UUID listing = activeListing(seller);
			Transaction offer = offers.offer(buyer, listing, 450_000, null, null);

			assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(tx -> {
				offers.accept(seller, offer.getId(), null, null);
				throw new IllegalStateException("crash after the transition");
			})).isInstanceOf(IllegalStateException.class);

			assertThat(transactionStatus(offer.getId())).isEqualTo("OFFERED");
			assertThat(historyRows(offer.getId(), "ACCEPT")).isZero();
			assertThat(listingStatus(listing)).isEqualTo("ACTIVE");
		}

	}

	@Nested
	@DisplayName("UC-TX-07/08 complete, UC-TX-09 cancel")
	class CompleteAndCancel {

		@Test
		@DisplayName("both confirmations: COMPLETED, listing SOLD, TransactionCompleted once; confirming again is idempotent")
		void complete() {
			Transaction transaction = acceptedOffer();
			UUID listing = transaction.getListingId();

			completion.confirm(seller, TradeRole.SELLER, transaction.getId(), null, null);
			completion.confirm(buyer, TradeRole.BUYER, transaction.getId(), null, null);
			completion.confirm(buyer, TradeRole.BUYER, transaction.getId(), 0L, null);

			assertThat(transactionStatus(transaction.getId())).isEqualTo("COMPLETED");
			assertThat(listingStatus(listing)).isEqualTo("SOLD");
			assertThat(events.stream(TransactionCompleted.class)
				.filter(e -> e.transactionId().equals(transaction.getId()))).singleElement()
				.satisfies(e -> assertThat(e.autoConfirmed()).isFalse());
		}

		@Test
		@DisplayName("cancel: listing ACTIVE again, confirmed meeting cancelled, late flag and LateCancellationRecorded")
		void lateCancel() {
			Transaction transaction = acceptedOffer();
			Appointment meeting = appointments.propose(buyer, transaction.getId(),
					new MeetingPlan(Instant.now().plus(Duration.ofMinutes(90)), "Công viên 23/9", null, null));
			appointments.confirm(seller, meeting.getId());

			completion.cancel(buyer, transaction.getId(), null, CancelReason.CHANGED_MIND, "Đổi ý", null);

			assertThat(transactionStatus(transaction.getId())).isEqualTo("CANCELLED");
			assertThat(listingStatus(transaction.getListingId())).isEqualTo("ACTIVE");
			assertThat(jdbc.sql("SELECT status FROM appointments WHERE id = :id")
				.param("id", meeting.getId())
				.query(String.class)
				.single()).isEqualTo("CANCELLED");
			assertThat(events.stream(TransactionCancelled.class)
				.filter(e -> e.transactionId().equals(transaction.getId()))).singleElement()
				.satisfies(e -> assertThat(e.lateCancellation()).isTrue());
			assertThat(events.stream(LateCancellationRecorded.class)
				.filter(e -> e.transactionId().equals(transaction.getId()))).singleElement()
				.satisfies(e -> assertThat(e.userId()).isEqualTo(buyer));
			assertThat(events.stream(AppointmentCancelled.class).filter(e -> e.appointmentId().equals(meeting.getId())))
				.hasSize(1);
		}

		@Test
		@DisplayName("after a confirmation a cancel is 409 CONFIRMATION_RECORDED")
		void cancelAfterConfirmation() {
			Transaction transaction = acceptedOffer();
			completion.confirm(seller, TradeRole.SELLER, transaction.getId(), null, null);

			assertCode(() -> completion.cancel(buyer, transaction.getId(), null, CancelReason.OTHER, null, null),
					"CONFIRMATION_RECORDED");
		}

	}

	@Nested
	@DisplayName("UC-TX-05 reserve, UC-LS-05 mark sold, deny")
	class Deals {

		@Test
		@DisplayName("reserve for a chat partner: ACCEPTED, listing RESERVED, the open offers rejected")
		void reserve() {
			UUID listing = activeListing(seller);
			Transaction otherOffer = offers.offer(UUID.randomUUID(), listing, 400_000, null, null);
			Transaction ownOffer = offers.offer(buyer, listing, 420_000, null, null);

			Transaction reservation = deals.reserve(seller, listing, buyer, 480_000L, null);

			assertThat(reservation.getCurrentPrice()).isEqualTo(480_000);
			assertThat(listingStatus(listing)).isEqualTo("RESERVED");
			assertThat(reservedBy(listing)).isEqualTo(reservation.getId());
			assertThat(transactionStatus(otherOffer.getId())).isEqualTo("REJECTED");
			assertThat(transactionStatus(ownOffer.getId())).isEqualTo("REJECTED");
		}

		@Test
		@DisplayName("reserve and mark sold need a chat partner (422 NOT_A_CHAT_PARTNER) who can still trade")
		void chatPartnerRequired() {
			UUID listing = activeListing(seller);
			when(chatPartners.isChatPartner(listing, buyer)).thenReturn(false);

			assertCode(() -> deals.reserve(seller, listing, buyer, null, null), "NOT_A_CHAT_PARTNER");
			assertCode(() -> deals.markSold(seller, listing, buyer, null, null), "NOT_A_CHAT_PARTNER");
			UUID locked = UUID.randomUUID();
			when(standing.isActiveWithVerifiedPhone(locked)).thenReturn(false);
			assertCode(() -> deals.markSold(seller, listing, locked, null, null), "COUNTERPART_UNAVAILABLE");
			assertCode(() -> deals.reserve(buyer, listing, seller, null, null), "LISTING_NOT_FOUND");
		}

		@Test
		@DisplayName("branch B then deny: SOLD with SaleMarked, then CANCELLED BUYER_DENIED, listing ACTIVE, SaleDenied")
		void markSoldThenDeny() {
			UUID listing = activeListing(seller);

			Transaction sale = deals.markSold(seller, listing, buyer, null, null);

			assertThat(listingStatus(listing)).isEqualTo("SOLD");
			assertThat(events.stream(SaleMarked.class).filter(e -> e.transactionId().equals(sale.getId()))).hasSize(1);
			deals.denySale(buyer, sale.getId(), null, null);

			assertThat(transactionStatus(sale.getId())).isEqualTo("CANCELLED");
			assertThat(listingStatus(listing)).isEqualTo("ACTIVE");
			assertThat(events.stream(SaleDenied.class).filter(e -> e.transactionId().equals(sale.getId()))).hasSize(1);
			assertThat(events.stream(TransactionCancelled.class).filter(e -> e.transactionId().equals(sale.getId())))
				.singleElement()
				.satisfies(e -> assertThat(e.reasonCode()).isEqualTo("BUYER_DENIED"));
		}

		@Test
		@DisplayName("branch A: the ACCEPTED transaction's sale makes the listing SOLD; another buyer is refused")
		void markHeldSale() {
			Transaction transaction = acceptedOffer();
			UUID listing = transaction.getListingId();

			assertCode(() -> deals.markSold(seller, listing, UUID.randomUUID(), null, null),
					"LISTING_ALREADY_RESERVED");
			Transaction sale = deals.markSold(seller, listing, null, null, null);

			assertThat(sale.getId()).isEqualTo(transaction.getId());
			assertThat(sale.getSellerConfirmedAt()).isNotNull();
			assertThat(listingStatus(listing)).isEqualTo("SOLD");
			completion.confirm(buyer, TradeRole.BUYER, sale.getId(), null, null);
			assertThat(transactionStatus(sale.getId())).isEqualTo("COMPLETED");
			assertThat(listingStatus(listing)).isEqualTo("SOLD");
		}

	}

	@Nested
	@DisplayName("reactions to other modules")
	class Listeners {

		@Test
		@DisplayName("LS-W5: a REMOVED listing rejects its offers and cancels its ACCEPTED transaction; twice changes nothing")
		void listingRemoved() {
			Transaction accepted = acceptedOffer();
			UUID listing = accepted.getListingId();
			jdbc.sql("""
					UPDATE listings SET status = 'REMOVED', removal_reason = 'Hàng cấm', reserved_transaction_id = NULL
					WHERE id = :id""").param("id", listing).update();
			ListingStatusChanged removed = new ListingStatusChanged(listing, seller, "RESERVED", "REMOVED",
					Instant.now());

			transactionTemplate.executeWithoutResult(tx -> listeners.listingChanged(listing, removed.toStatus()));
			transactionTemplate.executeWithoutResult(tx -> listeners.listingChanged(listing, removed.toStatus()));

			assertThat(transactionStatus(accepted.getId())).isEqualTo("CANCELLED");
			assertThat(historyRows(accepted.getId(), "CANCEL")).isOne();
			assertThat(listingStatus(listing)).isEqualTo("REMOVED");
		}

		@Test
		@DisplayName("FR-TX-15: a sanctioned user's offers are rejected and ACCEPTED transactions cancelled")
		void sanction() {
			Transaction accepted = acceptedOffer();
			Transaction offer = offers.offer(buyer, activeListing(UUID.randomUUID()), 1_000, null, null);

			transactionTemplate.executeWithoutResult(tx -> listeners.userSanctioned(buyer));

			assertThat(transactionStatus(offer.getId())).isEqualTo("REJECTED");
			assertThat(transactionStatus(accepted.getId())).isEqualTo("CANCELLED");
			assertThat(listingStatus(accepted.getListingId())).isEqualTo("ACTIVE");
			assertThat(jdbc.sql("SELECT cancel_note FROM transactions WHERE id = :id")
				.param("id", accepted.getId())
				.query(String.class)
				.single()).isEqualTo("SANCTION");
		}

	}

	@Nested
	@DisplayName("UC-TX-11 history")
	class History {

		@Test
		@DisplayName("FR-TX-14: newest first by role and status with a cursor; a stranger gets 404")
		void listAndDetail() {
			UUID me = UUID.randomUUID();
			Transaction older = offers.offer(me, activeListing(seller), 1_000, null, null);
			Transaction newer = offers.offer(me, activeListing(seller), 2_000, null, null);
			offers.withdraw(me, older.getId(), null, null);

			var firstPage = queries.list(me, null, List.of(), null, 1);
			var secondPage = queries.list(me, null, List.of(), firstPage.nextCursor(), 1);
			var withdrawnOnly = queries.list(me, TradeRole.BUYER,
					List.of(vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus.WITHDRAWN), null, 10);

			assertThat(firstPage.items()).extracting(s -> s.id()).containsExactly(newer.getId());
			assertThat(firstPage.hasMore()).isTrue();
			assertThat(secondPage.items()).extracting(s -> s.id()).containsExactly(older.getId());
			assertThat(withdrawnOnly.items()).extracting(s -> s.id()).containsExactly(older.getId());
			var detail = queries.detail(me, older.getId());
			assertThat(detail.timeline()).extracting(h -> h.action()).containsExactly("OFFER", "WITHDRAW");
			assertThat(detail.summary().listingTitle()).isEqualTo("Xe đạp");
			assertCode(() -> queries.detail(UUID.randomUUID(), older.getId()), "TRANSACTION_NOT_FOUND");
		}

	}

	private Transaction acceptedOffer() {
		UUID listing = activeListing(seller);
		Transaction offer = offers.offer(buyer, listing, 450_000, null, null);
		return offers.accept(seller, offer.getId(), null, null);
	}

	static void assertCode(ThrowingCallable call, String code) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(code);
	}

}

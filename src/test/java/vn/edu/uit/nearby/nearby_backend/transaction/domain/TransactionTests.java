package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.PRICE;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.TIMINGS;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.accepted;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.deal;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.markedSold;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.offered;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.reserved;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction.Created;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction.NewDeal;

class TransactionTests {

	@Nested
	@DisplayName("creation (UC-TX-01, UC-TX-05, UC-LS-05)")
	class Creation {

		@Test
		@DisplayName("FR-TX-01: an offer is OFFERED at a fixed price for 48 hours, written as OFFER by the buyer")
		void offer() {
			NewDeal deal = deal(PRICE);

			Created created = Transaction.offer(deal, OfferTerms.of(450_000, " Còn không? ", PRICE, true), NOW,
					TIMINGS);

			Transaction offer = created.transaction();
			assertThat(offer.getStatus()).isEqualTo(TransactionStatus.OFFERED);
			assertThat(offer.getOrigin()).isEqualTo(TransactionOrigin.OFFER);
			assertThat(offer.getCurrentPrice()).isEqualTo(450_000);
			assertThat(offer.getListPrice()).isEqualTo(PRICE);
			assertThat(offer.getNote()).isEqualTo("Còn không?");
			assertThat(offer.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofHours(48)));
			assertThat(offer.getPaymentMethod()).isEqualTo(PaymentMethod.CASH);
			assertThat(offer.getPaymentStatus()).isEqualTo(Transaction.NO_PAYMENT);
			assertThat(created.history()).isEqualTo(new HistoryEntry(null, TransactionStatus.OFFERED,
					TransactionAction.OFFER, 450_000L, Actor.user(deal.buyerId()), null));
		}

		@Test
		@DisplayName("BR-01: the seller cannot trade on their own listing (422 SELF_ACTION_NOT_ALLOWED)")
		void ownListing() {
			UUID seller = UUID.randomUUID();
			NewDeal own = new NewDeal(UUID.randomUUID(), seller, seller, PRICE);

			assertCode(() -> Transaction.offer(own, OfferTerms.of(PRICE, null, PRICE, false), NOW, TIMINGS),
					UnprocessableRequestException.class, "SELF_ACTION_NOT_ALLOWED");
			assertCode(() -> Transaction.reserve(own, PRICE, NOW, TIMINGS), UnprocessableRequestException.class,
					"SELF_ACTION_NOT_ALLOWED");
		}

		@Test
		@DisplayName("FR-TX-05: a reservation starts ACCEPTED for 7 days, written as RESERVE by the seller")
		void reservation() {
			NewDeal deal = deal(PRICE);

			Created created = Transaction.reserve(deal, 480_000, NOW, TIMINGS);

			Transaction reservation = created.transaction();
			assertThat(reservation.getStatus()).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(reservation.getOrigin()).isEqualTo(TransactionOrigin.RESERVATION);
			assertThat(reservation.getAcceptedAt()).isEqualTo(NOW);
			assertThat(reservation.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
			assertThat(created.history().action()).isEqualTo(TransactionAction.RESERVE);
			assertThat(created.history().actor()).isEqualTo(Actor.user(deal.sellerId()));
		}

		@Test
		@DisplayName("FR-LS-09: a marked sale starts ACCEPTED with the seller's confirmation and a 72 h countdown")
		void markSold() {
			Transaction sale = markedSold();

			assertThat(sale.getStatus()).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(sale.getOrigin()).isEqualTo(TransactionOrigin.MARK_SOLD);
			assertThat(sale.getSaleMarkedAt()).isEqualTo(NOW);
			assertThat(sale.getSellerConfirmedAt()).isEqualTo(NOW);
			assertThat(sale.getAutoCompleteAt()).isEqualTo(NOW.plus(Duration.ofHours(72)));
			assertThat(sale.getExpiresAt()).isNull();
		}

		@Test
		@DisplayName("BR-09: a free item is reserved or sold at 0, never at a price; never below 0")
		void dealPrices() {
			assertCode(() -> Transaction.reserve(deal(0), 10_000, NOW, TIMINGS), UnprocessableRequestException.class,
					"INVALID_OFFER_PRICE");
			assertCode(() -> Transaction.markSold(deal(PRICE), -1, NOW, TIMINGS), UnprocessableRequestException.class,
					"INVALID_OFFER_PRICE");
			assertThat(Transaction.reserve(deal(0), 0, NOW, TIMINGS).transaction().isFree()).isTrue();
		}

	}

	@Nested
	@DisplayName("respond and withdraw (UC-TX-03, UC-TX-04)")
	class RespondAndWithdraw {

		@Test
		@DisplayName("FR-TX-03: the seller accepts at the offered price; 7-day period starts")
		void accept() {
			Transaction offer = offered();
			Instant later = NOW.plus(Duration.ofHours(1));

			HistoryEntry entry = offer.accept(offer.getSellerId(), later, TIMINGS);

			assertThat(offer.getStatus()).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(offer.getCurrentPrice()).isEqualTo(450_000);
			assertThat(offer.getAcceptedAt()).isEqualTo(later);
			assertThat(offer.getExpiresAt()).isEqualTo(later.plus(Duration.ofDays(7)));
			assertThat(entry.from()).isEqualTo(TransactionStatus.OFFERED);
			assertThat(entry.to()).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(entry.action()).isEqualTo(TransactionAction.ACCEPT);
		}

		@Test
		@DisplayName("FR-TX-03: only the seller answers (403); a stranger does not see the transaction (404)")
		void onlyTheSellerAnswers() {
			Transaction offer = offered();

			assertCode(() -> offer.accept(offer.getBuyerId(), NOW, TIMINGS), OperationNotAllowedException.class,
					"ACCESS_DENIED");
			assertCode(() -> offer.reject(UUID.randomUUID(), null, NOW), ResourceNotFoundException.class,
					"TRANSACTION_NOT_FOUND");
		}

		@Test
		@DisplayName("FR-TX-03: an offer at exactly 48 hours can no longer be accepted; 1 s before it can")
		void acceptBeforeExpiry() {
			Transaction late = offered();
			Transaction inTime = offered();

			assertCode(() -> late.accept(late.getSellerId(), NOW.plus(Duration.ofHours(48)), TIMINGS),
					ConflictException.class, "TRANSACTION_NOT_OFFERED");
			inTime.accept(inTime.getSellerId(), NOW.plus(Duration.ofHours(48)).minusSeconds(1), TIMINGS);
			assertThat(inTime.getStatus()).isEqualTo(TransactionStatus.ACCEPTED);
		}

		@Test
		void reject() {
			Transaction offer = offered();

			HistoryEntry entry = offer.reject(offer.getSellerId(), "Đã có người hỏi trước", NOW);

			assertThat(offer.getStatus()).isEqualTo(TransactionStatus.REJECTED);
			assertThat(offer.getExpiresAt()).isNull();
			assertThat(entry.reason()).isEqualTo("Đã có người hỏi trước");
		}

		@Test
		@DisplayName("FR-TX-04: the buyer withdraws an OFFERED transaction; an ACCEPTED one is 409")
		void withdraw() {
			Transaction offer = offered();
			Transaction acceptedOne = accepted();

			assertThat(offer.withdraw(offer.getBuyerId(), NOW).to()).isEqualTo(TransactionStatus.WITHDRAWN);
			assertCode(() -> acceptedOne.withdraw(acceptedOne.getBuyerId(), NOW), ConflictException.class,
					"TRANSACTION_ALREADY_ACCEPTED");
			assertCode(() -> offer.withdraw(offer.getBuyerId(), NOW), ConflictException.class,
					"TRANSACTION_NOT_OFFERED");
			assertCode(() -> offer.withdraw(offer.getSellerId(), NOW), OperationNotAllowedException.class,
					"ACCESS_DENIED");
		}

	}

	@Nested
	@DisplayName("final states (tab:sm-tx)")
	class FinalStates {

		static Stream<Arguments> finalTransactions() {
			return Stream.of(Arguments.of("COMPLETED", (Supplier<Transaction>) TransactionFixtures::completed),
					Arguments.of("REJECTED", (Supplier<Transaction>) TransactionFixtures::rejected),
					Arguments.of("WITHDRAWN", (Supplier<Transaction>) TransactionFixtures::withdrawn),
					Arguments.of("EXPIRED", (Supplier<Transaction>) TransactionFixtures::expired),
					Arguments.of("CANCELLED", (Supplier<Transaction>) TransactionFixtures::cancelled));
		}

		@ParameterizedTest(name = "{0}")
		@MethodSource("finalTransactions")
		@DisplayName("no user action leaves a final state")
		void userActionsAreRefused(String name, Supplier<Transaction> fixture) {
			List<Consumer<Transaction>> actions = List.of(t -> t.accept(t.getSellerId(), NOW, TIMINGS),
					t -> t.reject(t.getSellerId(), null, NOW), t -> t.withdraw(t.getBuyerId(), NOW),
					t -> t.cancel(t.getBuyerId(), CancelReason.OTHER, null, null, NOW, TIMINGS),
					t -> t.denySale(t.getBuyerId(), NOW, TIMINGS),
					t -> t.markSoldToBuyer(t.getSellerId(), NOW, TIMINGS), t -> t.hold(Actor.system(), null, NOW));

			for (Consumer<Transaction> action : actions) {
				Transaction transaction = fixture.get();
				TransactionStatus before = transaction.getStatus();

				assertThatThrownBy(() -> action.accept(transaction)).isInstanceOf(ConflictException.class);
				assertThat(transaction.getStatus()).isEqualTo(before);
			}
		}

		@ParameterizedTest(name = "{0}")
		@MethodSource("finalTransactions")
		@DisplayName("system actions on a final state change nothing")
		void systemActionsChangeNothing(String name, Supplier<Transaction> fixture) {
			Transaction transaction = fixture.get();
			TransactionStatus before = transaction.getStatus();
			Instant farFuture = NOW.plus(Duration.ofDays(60));

			assertThat(transaction.expireIfDue(farFuture)).isEmpty();
			assertThat(transaction.autoCompleteIfDue(farFuture)).isEmpty();
			for (SystemClosure cause : SystemClosure.values()) {
				assertThat(transaction.closeBySystem(cause, farFuture)).isEmpty();
			}
			assertThat(transaction.getStatus()).isEqualTo(before);
		}

	}

	@Nested
	@DisplayName("confirm and complete (UC-TX-07, UC-TX-08, FR-TX-08)")
	class Complete {

		@Test
		@DisplayName("the first confirmation starts the 72 h countdown and ends the 7-day expiry")
		void firstConfirmation() {
			Transaction transaction = accepted();
			Instant at = NOW.plus(Duration.ofDays(1));

			Optional<HistoryEntry> entry = transaction.confirmHandover(transaction.getSellerId(), at, TIMINGS);

			assertThat(entry).get().extracting(HistoryEntry::to).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(transaction.getSellerConfirmedAt()).isEqualTo(at);
			assertThat(transaction.getAutoCompleteAt()).isEqualTo(at.plus(Duration.ofHours(72)));
			assertThat(transaction.getExpiresAt()).isNull();
		}

		@Test
		@DisplayName("both confirmations complete it, not auto-confirmed; history says ACCEPTED -> COMPLETED")
		void bothConfirmations() {
			Transaction transaction = accepted();
			transaction.confirmReceipt(transaction.getBuyerId(), NOW, TIMINGS);

			HistoryEntry entry = transaction.confirmHandover(transaction.getSellerId(), NOW.plusSeconds(60), TIMINGS)
				.orElseThrow();

			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
			assertThat(transaction.isAutoConfirmed()).isFalse();
			assertThat(transaction.getCompletedAt()).isEqualTo(NOW.plusSeconds(60));
			assertThat(transaction.getAutoCompleteAt()).isNull();
			assertThat(entry.from()).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(entry.to()).isEqualTo(TransactionStatus.COMPLETED);
			assertThat(entry.action()).isEqualTo(TransactionAction.CONFIRM_HANDOVER);
		}

		@Test
		@DisplayName("FR-TX-08: confirming twice is idempotent, also after completion")
		void confirmingTwice() {
			Transaction transaction = accepted();
			transaction.confirmHandover(transaction.getSellerId(), NOW, TIMINGS);

			assertThat(transaction.confirmHandover(transaction.getSellerId(), NOW.plusSeconds(5), TIMINGS)).isEmpty();
			assertThat(transaction.getSellerConfirmedAt()).isEqualTo(NOW);
			transaction.confirmReceipt(transaction.getBuyerId(), NOW, TIMINGS);
			assertThat(transaction.confirmReceipt(transaction.getBuyerId(), NOW, TIMINGS)).isEmpty();
		}

		@Test
		@DisplayName("each party confirms only its own side")
		void ownSideOnly() {
			Transaction transaction = accepted();

			assertCode(() -> transaction.confirmHandover(transaction.getBuyerId(), NOW, TIMINGS),
					OperationNotAllowedException.class, "ACCESS_DENIED");
			assertCode(() -> transaction.confirmReceipt(transaction.getSellerId(), NOW, TIMINGS),
					OperationNotAllowedException.class, "ACCESS_DENIED");
		}

		@Test
		@DisplayName("confirming an OFFERED transaction is 409 TRANSACTION_NOT_ACCEPTED")
		void confirmOffered() {
			Transaction offer = offered();

			assertCode(() -> offer.confirmReceipt(offer.getBuyerId(), NOW, TIMINGS), ConflictException.class,
					"TRANSACTION_NOT_ACCEPTED");
		}

		@Test
		@DisplayName("FR-TX-08: one confirmation completes at 72 h exactly, not 1 s before, with auto_confirmed")
		void autoComplete() {
			Transaction transaction = accepted();
			transaction.confirmHandover(transaction.getSellerId(), NOW, TIMINGS);

			assertThat(transaction.autoCompleteIfDue(NOW.plus(Duration.ofHours(72)).minusSeconds(1))).isEmpty();
			HistoryEntry entry = transaction.autoCompleteIfDue(NOW.plus(Duration.ofHours(72))).orElseThrow();

			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
			assertThat(transaction.isAutoConfirmed()).isTrue();
			assertThat(entry.from()).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(entry.action()).isEqualTo(TransactionAction.AUTO_COMPLETE);
			assertThat(entry.actor()).isEqualTo(Actor.system());
			assertThat(transaction.autoCompleteIfDue(NOW.plus(Duration.ofHours(80)))).isEmpty();
		}

		@Test
		@DisplayName("without any confirmation nothing auto-completes")
		void noConfirmationNoAutoComplete() {
			assertThat(accepted().autoCompleteIfDue(NOW.plus(Duration.ofDays(6)))).isEmpty();
		}

		@Test
		@DisplayName("UC-LS-05 A: marking an ACCEPTED transaction sold counts as the handover")
		void markSoldToBuyer() {
			Transaction transaction = reserved();

			HistoryEntry entry = transaction.markSoldToBuyer(transaction.getSellerId(), NOW, TIMINGS);

			assertThat(entry.action()).isEqualTo(TransactionAction.MARK_SOLD);
			assertThat(transaction.getSaleMarkedAt()).isEqualTo(NOW);
			assertThat(transaction.getSellerConfirmedAt()).isEqualTo(NOW);
			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.ACCEPTED);
		}

		@Test
		@DisplayName("UC-LS-05 A: marking sold after the buyer's confirmation completes the transaction")
		void markSoldAfterReceipt() {
			Transaction transaction = reserved();
			transaction.confirmReceipt(transaction.getBuyerId(), NOW, TIMINGS);

			HistoryEntry entry = transaction.markSoldToBuyer(transaction.getSellerId(), NOW, TIMINGS);

			assertThat(entry.from()).isEqualTo(TransactionStatus.ACCEPTED);
			assertThat(entry.to()).isEqualTo(TransactionStatus.COMPLETED);
		}

	}

	@Nested
	@DisplayName("deny a marked sale (UC-TX-08 A6, FR-LS-09)")
	class DenySale {

		@Test
		@DisplayName("within 72 h the buyer denies: CANCELLED with BUYER_DENIED, no late flag")
		void deny() {
			Transaction sale = markedSold();

			HistoryEntry entry = sale.denySale(sale.getBuyerId(), NOW.plus(Duration.ofHours(71)), TIMINGS);

			assertThat(sale.getStatus()).isEqualTo(TransactionStatus.CANCELLED);
			assertThat(sale.getCancelReason()).isEqualTo(CancelReason.BUYER_DENIED);
			assertThat(sale.getCancelledBy()).isEqualTo(sale.getBuyerId());
			assertThat(sale.isLateCancellation()).isFalse();
			assertThat(sale.getAutoCompleteAt()).isNull();
			assertThat(entry.action()).isEqualTo(TransactionAction.DENY_SALE);
		}

		@Test
		@DisplayName("at 72 h or without a marked sale it is 409 SALE_DENY_WINDOW_CLOSED; after completion TRANSACTION_NOT_ACCEPTED")
		void windowClosed() {
			Transaction late = markedSold();
			Transaction confirmedByBuyer = reserved();
			confirmedByBuyer.markSoldToBuyer(confirmedByBuyer.getSellerId(), NOW, TIMINGS);
			Transaction notMarked = reserved();

			assertCode(() -> late.denySale(late.getBuyerId(), NOW.plus(Duration.ofHours(72)), TIMINGS),
					ConflictException.class, "SALE_DENY_WINDOW_CLOSED");
			assertCode(() -> notMarked.denySale(notMarked.getBuyerId(), NOW, TIMINGS), ConflictException.class,
					"SALE_DENY_WINDOW_CLOSED");
			confirmedByBuyer.confirmReceipt(confirmedByBuyer.getBuyerId(), NOW, TIMINGS);
			assertCode(() -> confirmedByBuyer.denySale(confirmedByBuyer.getBuyerId(), NOW, TIMINGS),
					ConflictException.class, "TRANSACTION_NOT_ACCEPTED");
		}

		@Test
		void onlyTheBuyerDenies() {
			Transaction sale = markedSold();

			assertCode(() -> sale.denySale(sale.getSellerId(), NOW, TIMINGS), OperationNotAllowedException.class,
					"ACCESS_DENIED");
		}

	}

	@Nested
	@DisplayName("cancel (UC-TX-09, FR-TX-10)")
	class Cancel {

		@Test
		@DisplayName("a party cancels with a reason; the note is kept; the timers stop")
		void cancel() {
			Transaction transaction = accepted();

			HistoryEntry entry = transaction.cancel(transaction.getSellerId(), CancelReason.ITEM_UNAVAILABLE,
					" Hỏng rồi ", null, NOW, TIMINGS);

			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.CANCELLED);
			assertThat(transaction.getCancelReason()).isEqualTo(CancelReason.ITEM_UNAVAILABLE);
			assertThat(transaction.getCancelNote()).isEqualTo("Hỏng rồi");
			assertThat(transaction.getCancelledBy()).isEqualTo(transaction.getSellerId());
			assertThat(transaction.getCancelledAt()).isEqualTo(NOW);
			assertThat(transaction.getExpiresAt()).isNull();
			assertThat(entry.reason()).isEqualTo("ITEM_UNAVAILABLE");
		}

		@Test
		@DisplayName("BR-13: 2 h before a confirmed meeting is late; 2 h 1 min before is not")
		void lateCancellation() {
			Instant meeting = NOW.plus(Duration.ofDays(1));
			Transaction late = accepted();
			Transaction inTime = accepted();

			late.cancel(late.getBuyerId(), CancelReason.CHANGED_MIND, null, meeting, meeting.minus(Duration.ofHours(2)),
					TIMINGS);
			inTime.cancel(inTime.getBuyerId(), CancelReason.CHANGED_MIND, null, meeting,
					meeting.minus(Duration.ofMinutes(121)), TIMINGS);

			assertThat(late.isLateCancellation()).isTrue();
			assertThat(inTime.isLateCancellation()).isFalse();
		}

		@Test
		@DisplayName("FR-TX-10: a missing reason or BUYER_DENIED from a user is 400")
		void reasonRequired() {
			Transaction transaction = accepted();

			assertCode(() -> transaction.cancel(transaction.getBuyerId(), null, null, null, NOW, TIMINGS),
					InvalidRequestException.class, "VALIDATION_FAILED");
			assertCode(() -> transaction.cancel(transaction.getBuyerId(), CancelReason.BUYER_DENIED, null, null, NOW,
					TIMINGS), InvalidRequestException.class, "VALIDATION_FAILED");
		}

		@Test
		@DisplayName("after a confirmation it is 409 CONFIRMATION_RECORDED; an OFFERED one is TRANSACTION_NOT_ACCEPTED")
		void notCancellable() {
			Transaction confirmed = accepted();
			confirmed.confirmHandover(confirmed.getSellerId(), NOW, TIMINGS);
			Transaction offer = offered();

			assertCode(() -> confirmed.cancel(confirmed.getBuyerId(), CancelReason.OTHER, null, null, NOW, TIMINGS),
					ConflictException.class, "CONFIRMATION_RECORDED");
			assertCode(() -> offer.cancel(offer.getBuyerId(), CancelReason.OTHER, null, null, NOW, TIMINGS),
					ConflictException.class, "TRANSACTION_NOT_ACCEPTED");
		}

		@Test
		@DisplayName("a stranger cannot cancel (404)")
		void stranger() {
			Transaction transaction = accepted();

			assertCode(() -> transaction.cancel(UUID.randomUUID(), CancelReason.OTHER, null, null, NOW, TIMINGS),
					ResourceNotFoundException.class, "TRANSACTION_NOT_FOUND");
		}

		@Test
		void aLongNoteIsCut() {
			Transaction transaction = accepted();

			transaction.cancel(transaction.getBuyerId(), CancelReason.OTHER, "x".repeat(250), null, NOW, TIMINGS);

			assertThat(transaction.getCancelNote()).hasSize(Transaction.MAX_CANCEL_NOTE_LENGTH);
		}

	}

	@Nested
	@DisplayName("system closure (tab:sm-tx, FR-TX-15)")
	class SystemClose {

		@Test
		@DisplayName("an OFFERED transaction is REJECTED by the system with the cause")
		void offeredIsRejected() {
			Transaction offer = offered();

			HistoryEntry entry = offer.closeBySystem(SystemClosure.LISTING_TAKEN, NOW).orElseThrow();

			assertThat(offer.getStatus()).isEqualTo(TransactionStatus.REJECTED);
			assertThat(entry.actor()).isEqualTo(Actor.system());
			assertThat(entry.reason()).isEqualTo("LISTING_TAKEN");
		}

		@Test
		@DisplayName("an ACCEPTED transaction is CANCELLED (OTHER, cause as note, nobody's cancellation)")
		void acceptedIsCancelled() {
			Transaction transaction = accepted();

			transaction.closeBySystem(SystemClosure.SANCTION, NOW).orElseThrow();

			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.CANCELLED);
			assertThat(transaction.getCancelReason()).isEqualTo(CancelReason.OTHER);
			assertThat(transaction.getCancelNote()).isEqualTo("SANCTION");
			assertThat(transaction.getCancelledBy()).isNull();
			assertThat(transaction.isLateCancellation()).isFalse();
		}

		@Test
		@DisplayName("LISTING_TAKEN never touches the ACCEPTED transaction that took the listing")
		void listingTakenLeavesTheWinner() {
			Transaction transaction = accepted();

			assertThat(transaction.closeBySystem(SystemClosure.LISTING_TAKEN, NOW)).isEmpty();
			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.ACCEPTED);
		}

	}

	@Nested
	@DisplayName("expiry (UC-SY-02, FR-TX-12)")
	class Expiry {

		@Test
		@DisplayName("an offer expires at 48 h exactly, not 1 s before")
		void offerExpires() {
			Transaction offer = offered();

			assertThat(offer.expireIfDue(NOW.plus(Duration.ofHours(48)).minusSeconds(1))).isEmpty();
			HistoryEntry entry = offer.expireIfDue(NOW.plus(Duration.ofHours(48))).orElseThrow();

			assertThat(offer.getStatus()).isEqualTo(TransactionStatus.EXPIRED);
			assertThat(entry.action()).isEqualTo(TransactionAction.EXPIRE);
			assertThat(offer.expireIfDue(NOW.plus(Duration.ofHours(49)))).isEmpty();
		}

		@Test
		@DisplayName("an ACCEPTED transaction without a confirmation expires after 7 days")
		void acceptedExpires() {
			Transaction transaction = accepted();

			assertThat(transaction.expireIfDue(NOW.plus(Duration.ofDays(7)))).isPresent();
			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.EXPIRED);
		}

		@Test
		@DisplayName("with the money held it is CANCELLED instead, so the money is refunded")
		void moneyHeldIsCancelled() {
			Transaction transaction = accepted();
			transaction.recordPaymentStatus(Transaction.MONEY_HELD, NOW);

			HistoryEntry entry = transaction.expireIfDue(NOW.plus(Duration.ofDays(7))).orElseThrow();

			assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.CANCELLED);
			assertThat(transaction.getCancelReason()).isEqualTo(CancelReason.OTHER);
			assertThat(entry.action()).isEqualTo(TransactionAction.EXPIRE);
			assertThat(entry.to()).isEqualTo(TransactionStatus.CANCELLED);
		}

		@Test
		@DisplayName("a confirmation ends the 7-day expiry (R3)")
		void confirmedNeverExpires() {
			Transaction transaction = accepted();
			transaction.confirmReceipt(transaction.getBuyerId(), NOW, TIMINGS);

			assertThat(transaction.expireIfDue(NOW.plus(Duration.ofDays(30)))).isEmpty();
		}

	}

	@Nested
	@DisplayName("hold and resume (FR-TX-09)")
	class Hold {

		@Test
		@DisplayName("on hold, nothing expires or auto-completes and confirm and cancel are 409 DISPUTE_OPEN")
		void holdStopsEverything() {
			Transaction transaction = accepted();
			Transaction confirmed = accepted();
			confirmed.confirmHandover(confirmed.getSellerId(), NOW, TIMINGS);
			transaction.hold(Actor.system(), "ITEM_PROBLEM", NOW);
			confirmed.hold(Actor.system(), null, NOW);

			assertThat(transaction.expireIfDue(NOW.plus(Duration.ofDays(30)))).isEmpty();
			assertThat(confirmed.autoCompleteIfDue(NOW.plus(Duration.ofDays(30)))).isEmpty();
			assertCode(() -> transaction.confirmReceipt(transaction.getBuyerId(), NOW, TIMINGS),
					ConflictException.class, "DISPUTE_OPEN");
			assertCode(() -> transaction.cancel(transaction.getBuyerId(), CancelReason.OTHER, null, null, NOW, TIMINGS),
					ConflictException.class, "DISPUTE_OPEN");
			assertCode(() -> transaction.hold(Actor.system(), null, NOW), ConflictException.class, "DISPUTE_OPEN");
		}

		@Test
		@DisplayName("10 hours on hold move every deadline by 10 hours")
		void resumeShiftsDeadlines() {
			Transaction transaction = accepted();
			Transaction confirmed = accepted();
			confirmed.confirmHandover(confirmed.getSellerId(), NOW, TIMINGS);
			Instant expiry = transaction.getExpiresAt();
			Instant autoComplete = confirmed.getAutoCompleteAt();
			transaction.hold(Actor.system(), null, NOW);
			confirmed.hold(Actor.system(), null, NOW);

			HistoryEntry entry = transaction.resume(Actor.system(), "RESOLVED", NOW.plus(Duration.ofHours(10)))
				.orElseThrow();
			confirmed.resume(Actor.system(), null, NOW.plus(Duration.ofHours(10)));

			assertThat(transaction.getExpiresAt()).isEqualTo(expiry.plus(Duration.ofHours(10)));
			assertThat(confirmed.getAutoCompleteAt()).isEqualTo(autoComplete.plus(Duration.ofHours(10)));
			assertThat(transaction.isOnHold()).isFalse();
			assertThat(transaction.getHoldStartedAt()).isNull();
			assertThat(entry.action()).isEqualTo(TransactionAction.RESUME);
			assertThat(transaction.resume(Actor.system(), null, NOW)).isEmpty();
		}

		@Test
		void onlyAnAcceptedTransactionIsHeld() {
			Transaction offer = offered();

			assertCode(() -> offer.hold(Actor.system(), null, NOW), ConflictException.class,
					"TRANSACTION_NOT_ACCEPTED");
		}

	}

	@Nested
	class Participants {

		@Test
		void roles() {
			Transaction transaction = offered();

			assertThat(transaction.roleOf(transaction.getBuyerId())).isEqualTo(TradeRole.BUYER);
			assertThat(transaction.roleOf(transaction.getSellerId())).isEqualTo(TradeRole.SELLER);
			assertThat(transaction.counterpartOf(transaction.getBuyerId())).isEqualTo(transaction.getSellerId());
			assertThat(transaction.counterpartOf(transaction.getSellerId())).isEqualTo(transaction.getBuyerId());
			assertCode(() -> transaction.counterpartOf(UUID.randomUUID()), ResourceNotFoundException.class,
					"TRANSACTION_NOT_FOUND");
		}

		@Test
		@DisplayName("FR-TX-13: a stale version is 409 VERSION_CONFLICT")
		void version() {
			Transaction transaction = offered();

			transaction.requireVersion(0);
			assertCode(() -> transaction.requireVersion(3), ConflictException.class, "VERSION_CONFLICT");
		}

	}

	static void assertCode(ThrowingCallable call, Class<? extends BusinessException> type, String code) {
		assertThatThrownBy(call).isInstanceOf(type).extracting("code").isEqualTo(code);
	}

}

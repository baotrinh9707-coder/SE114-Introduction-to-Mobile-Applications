package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.time.Instant;
import java.util.UUID;

import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction.NewDeal;

final class TransactionFixtures {

	static final Instant NOW = Instant.parse("2026-11-24T03:00:00Z");

	static final TradeTimings TIMINGS = TradeTimings.defaults();

	static final long PRICE = 500_000;

	private TransactionFixtures() {
	}

	static NewDeal deal(long listPrice) {
		return new NewDeal(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), listPrice);
	}

	static Transaction offered() {
		NewDeal deal = deal(PRICE);
		return Transaction.offer(deal, OfferTerms.of(450_000, "Còn hàng không?", PRICE, true), NOW, TIMINGS)
			.transaction();
	}

	static Transaction accepted() {
		Transaction transaction = offered();
		transaction.accept(transaction.getSellerId(), NOW, TIMINGS);
		return transaction;
	}

	static Transaction reserved() {
		return Transaction.reserve(deal(PRICE), PRICE, NOW, TIMINGS).transaction();
	}

	static Transaction markedSold() {
		return Transaction.markSold(deal(PRICE), PRICE, NOW, TIMINGS).transaction();
	}

	static Transaction completed() {
		Transaction transaction = accepted();
		transaction.confirmHandover(transaction.getSellerId(), NOW, TIMINGS);
		transaction.confirmReceipt(transaction.getBuyerId(), NOW, TIMINGS);
		return transaction;
	}

	static Transaction rejected() {
		Transaction transaction = offered();
		transaction.reject(transaction.getSellerId(), null, NOW);
		return transaction;
	}

	static Transaction withdrawn() {
		Transaction transaction = offered();
		transaction.withdraw(transaction.getBuyerId(), NOW);
		return transaction;
	}

	static Transaction expired() {
		Transaction transaction = offered();
		transaction.expireIfDue(NOW.plus(TIMINGS.offerTtl()));
		return transaction;
	}

	static Transaction cancelled() {
		Transaction transaction = accepted();
		transaction.cancel(transaction.getBuyerId(), CancelReason.CHANGED_MIND, null, null, NOW, TIMINGS);
		return transaction;
	}

}

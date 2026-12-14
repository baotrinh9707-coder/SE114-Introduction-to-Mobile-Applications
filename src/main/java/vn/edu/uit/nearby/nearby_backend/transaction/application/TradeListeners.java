package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.UserSanctioned;
import vn.edu.uit.nearby.nearby_backend.listing.ListingStatusChanged;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.SystemClosure;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.ListingTradeLock;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository;

/**
 * Reactions to other modules ({@code tab:sm-tx} system rows). Each runs in its own
 * database transaction after the publisher committed, and a repeated event changes
 * nothing because the domain transitions skip final transactions.
 */
@Component
class TradeListeners {

	private static final String SOLD = "SOLD";

	private static final Set<String> GONE = Set.of("REMOVED", "DELETED");

	private final TransactionRepository transactions;

	private final TransactionTransitions transitions;

	private final TransactionEffects effects;

	private final ListingTradeLock listingLock;

	TradeListeners(TransactionRepository transactions, TransactionTransitions transitions, TransactionEffects effects,
			ListingTradeLock listingLock) {
		this.listingLock = listingLock;
		this.transactions = transactions;
		this.transitions = transitions;
		this.effects = effects;
	}

	/**
	 * LS-W5 (FR-LS-09 b): a SOLD listing rejects its open offers; a REMOVED or DELETED
	 * listing rejects them and cancels its ACCEPTED transaction too.
	 */
	@ApplicationModuleListener
	void onListingStatusChanged(ListingStatusChanged event) {
		listingChanged(event.listingId(), event.toStatus());
	}

	/**
	 * FR-TX-15: a suspended or banned user's open transactions end without a penalty for
	 * the other party.
	 */
	@ApplicationModuleListener
	void onUserSanctioned(UserSanctioned event) {
		userSanctioned(event.userId());
	}

	/**
	 * LS-W5 (FR-LS-09 b): a SOLD listing rejects its open offers; a REMOVED or DELETED
	 * listing rejects them and cancels its ACCEPTED transaction too. Runs in the caller's
	 * database transaction.
	 */
	void listingChanged(UUID listingId, String toStatus) {
		SystemClosure cause;
		if (SOLD.equals(toStatus)) {
			cause = SystemClosure.LISTING_TAKEN;
		}
		else if (GONE.contains(toStatus)) {
			cause = SystemClosure.LISTING_UNAVAILABLE;
		}
		else {
			return;
		}
		listingLock.lock(listingId);
		closeAll(transactions.findLockedByListing(listingId, TransactionStatus.openStatuses()), cause);
	}

	void userSanctioned(UUID userId) {
		closeAll(transactions.findLockedByParty(userId, TransactionStatus.openStatuses()), SystemClosure.SANCTION);
	}

	private void closeAll(List<Transaction> open, SystemClosure cause) {
		Instant now = transitions.now();
		open.forEach(transaction -> effects.closeBySystem(transaction, cause, now));
	}

}

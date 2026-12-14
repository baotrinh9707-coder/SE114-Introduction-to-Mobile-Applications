package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.ListingReservations;
import vn.edu.uit.nearby.nearby_backend.listing.ListingSnapshot;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.AppointmentStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.HistoryEntry;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.SystemClosure;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.AppointmentRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository;

/**
 * What follows a transition outside the transaction row ({@code tab:sm-tx} "Đến" column):
 * the listing state (through {@link ListingReservations}, DEC-LS-2), the competing
 * offers, the live appointment and the events. Runs in the caller's database transaction.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class TransactionEffects {

	private static final String SOLD = "SOLD";

	private final TransactionRepository transactions;

	private final AppointmentRepository appointments;

	private final TransactionTransitions transitions;

	private final ListingLookup listings;

	private final ListingReservations reservations;

	private final TradeEvents events;

	TransactionEffects(TransactionRepository transactions, AppointmentRepository appointments,
			TransactionTransitions transitions, ListingLookup listings, ListingReservations reservations,
			TradeEvents events) {
		this.transactions = transactions;
		this.appointments = appointments;
		this.transitions = transitions;
		this.listings = listings;
		this.reservations = reservations;
		this.events = events;
	}

	/**
	 * Every OFFERED transaction on the listing becomes REJECTED with {@code cause}
	 * ({@code tab:sm-tx}: another offer accepted, listing reserved, sold or gone).
	 */
	void rejectOpenOffers(UUID listingId, @Nullable UUID except, SystemClosure cause, Instant now) {
		List<Transaction> offers = transactions.findLockedByListing(listingId, List.of(TransactionStatus.OFFERED));
		for (Transaction offer : offers) {
			if (offer.getId().equals(except)) {
				continue;
			}
			offer.closeBySystem(cause, now).ifPresent(entry -> {
				transitions.record(offer, entry, null);
				events.offerRejected(offer, cause.name());
			});
		}
	}

	/**
	 * A transaction became ACCEPTED by an accepted offer or a reservation: the listing is
	 * RESERVED for it and the other offers are rejected.
	 */
	void accepted(Transaction transaction, Instant now) {
		reservations.reserve(transaction.getListingId(), transaction.getId());
		rejectOpenOffers(transaction.getListingId(), transaction.getId(), SystemClosure.LISTING_TAKEN, now);
		events.accepted(transaction);
	}

	/**
	 * A transaction is COMPLETED: a listing still RESERVED for it becomes SOLD (one
	 * marked sold already is), a CONFIRMED meeting is DONE and
	 * {@code TransactionCompleted} is published once.
	 */
	void completed(Transaction transaction, Instant now) {
		if (heldBy(transaction).isPresent()) {
			reservations.completeReservedSale(transaction.getListingId(), transaction.getId());
		}
		appointments.findLive(transaction.getId()).ifPresent(live -> live.closeWithTransaction(true, now));
		events.completed(transaction);
	}

	/**
	 * An ACCEPTED transaction ended as CANCELLED or EXPIRED: the listing goes back to
	 * ACTIVE when it is still reserved by, or marked sold for, this transaction; the live
	 * appointment is cancelled; the matching events are published.
	 */
	void ended(Transaction transaction, Instant now) {
		freeListing(transaction);
		appointments.findLive(transaction.getId()).ifPresent(live -> {
			AppointmentStatus before = live.closeWithTransaction(false, now);
			if (before == AppointmentStatus.CONFIRMED) {
				events.appointmentCancelled(live, transaction, null);
			}
		});
		if (transaction.getStatus() == TransactionStatus.EXPIRED) {
			events.expired(transaction);
		}
		else {
			events.cancelled(transaction);
		}
	}

	/**
	 * A system closure ({@code tab:sm-tx}) of one open transaction, with its effects.
	 * @return whether the transaction changed
	 */
	boolean closeBySystem(Transaction transaction, SystemClosure cause, Instant now) {
		TransactionStatus before = transaction.getStatus();
		Optional<HistoryEntry> entry = transaction.closeBySystem(cause, now);
		if (entry.isEmpty()) {
			return false;
		}
		transitions.record(transaction, entry.get(), null);
		if (before == TransactionStatus.OFFERED) {
			events.offerRejected(transaction, cause.name());
		}
		else {
			ended(transaction, now);
		}
		return true;
	}

	/**
	 * The CONFIRMED meeting time, if any, for the late-cancellation rule (BR-13).
	 */
	@Nullable Instant confirmedMeetingOf(UUID transactionId) {
		return appointments.findLive(transactionId)
			.filter(live -> live.getStatus() == AppointmentStatus.CONFIRMED)
			.map(Appointment::getMeetAt)
			.orElse(null);
	}

	private void freeListing(Transaction transaction) {
		Optional<ListingSnapshot> listing = listings.find(transaction.getListingId());
		if (listing.isEmpty()) {
			return;
		}
		if (heldBy(transaction, listing.get())) {
			reservations.release(transaction.getListingId(), transaction.getId());
		}
		else if (transaction.getSaleMarkedAt() != null && SOLD.equals(listing.get().status())) {
			reservations.revertDeniedSale(transaction.getListingId());
		}
	}

	private Optional<ListingSnapshot> heldBy(Transaction transaction) {
		return listings.find(transaction.getListingId()).filter(listing -> heldBy(transaction, listing));
	}

	private static boolean heldBy(Transaction transaction, ListingSnapshot listing) {
		return ListingSnapshot.RESERVED.equals(listing.status())
				&& transaction.getId().equals(listing.reservedTransactionId());
	}

}

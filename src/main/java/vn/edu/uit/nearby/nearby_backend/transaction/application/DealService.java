package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.areaverification.InteractionRange;
import vn.edu.uit.nearby.nearby_backend.identity.AccountStanding;
import vn.edu.uit.nearby.nearby_backend.identity.TradingGate;
import vn.edu.uit.nearby.nearby_backend.identity.UserBlocks;
import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.ListingReservations;
import vn.edu.uit.nearby.nearby_backend.listing.ListingSnapshot;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;
import vn.edu.uit.nearby.nearby_backend.transaction.ChatPartners;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.HistoryEntry;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.SystemClosure;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeTimings;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction.NewDeal;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;

/**
 * UC-TX-05 reserve for a chat partner, UC-LS-05 mark sold to a chat partner (branch A on
 * an ACCEPTED transaction, branch B for a chat partner without one) and UC-TX-08 A6 deny
 * a marked sale. "Sold outside the app" stays in the listing module (DEC-LS-3).
 */
@Service
public class DealService {

	private final TransactionTransitions transitions;

	private final TransactionEffects effects;

	private final TradeEvents events;

	private final ListingLookup listings;

	private final ListingReservations reservations;

	private final ChatPartners chatPartners;

	private final AccountStanding standing;

	private final TradingGate tradingGate;

	private final InteractionRange range;

	private final UserBlocks blocks;

	private final ListingSerialised serialised;

	DealService(TransactionTransitions transitions, TransactionEffects effects, TradeEvents events,
			ListingLookup listings, ListingReservations reservations, ChatPartners chatPartners,
			AccountStanding standing, TradingGate tradingGate, InteractionRange range, UserBlocks blocks,
			ListingSerialised serialised) {
		this.serialised = serialised;
		this.transitions = transitions;
		this.effects = effects;
		this.events = events;
		this.listings = listings;
		this.reservations = reservations;
		this.chatPartners = chatPartners;
		this.standing = standing;
		this.tradingGate = tradingGate;
		this.range = range;
		this.blocks = blocks;
	}

	/**
	 * UC-TX-05 (FR-TX-05): an ACCEPTED transaction for a chat partner at the agreed price
	 * (the list price when none is given); the listing is RESERVED and the open offers
	 * are rejected, the buyer's own offer included.
	 */
	public Transaction reserve(UUID sellerId, UUID listingId, UUID buyerId, @Nullable Long agreedPrice,
			@Nullable UUID idempotencyKey) {
		return serialised.run(listingId, () -> reserveHeld(sellerId, listingId, buyerId, agreedPrice, idempotencyKey));
	}

	private Transaction reserveHeld(UUID sellerId, UUID listingId, UUID buyerId, @Nullable Long agreedPrice,
			@Nullable UUID idempotencyKey) {
		ListingSnapshot listing = ownedActiveListing(sellerId, listingId);
		requireEligibleBuyer(listing, buyerId);
		range.requireWithinRange(buyerId, listing.publicPoint());
		Instant now = transitions.now();
		effects.rejectOpenOffers(listingId, null, SystemClosure.LISTING_TAKEN, now);
		Transaction.Created created = Transaction.reserve(deal(listing, buyerId), priceOf(listing, agreedPrice), now,
				transitions.timings());
		Transaction reservation = recordNewDeal(created, idempotencyKey);
		effects.accepted(reservation, now);
		return reservation;
	}

	/**
	 * UC-LS-05: with an ACCEPTED transaction the seller marks it sold to its buyer
	 * (branch A, {@code buyerId} may be omitted); otherwise a new ACCEPTED transaction
	 * with the seller's confirmation is created for the chosen chat partner (branch B).
	 * The listing becomes SOLD and the buyer may deny within
	 * {@code trade.sale_deny_hours}.
	 */
	public Transaction markSold(UUID sellerId, UUID listingId, @Nullable UUID buyerId, @Nullable Long agreedPrice,
			@Nullable UUID idempotencyKey) {
		return serialised.run(listingId, () -> markSoldHeld(sellerId, listingId, buyerId, agreedPrice, idempotencyKey));
	}

	private Transaction markSoldHeld(UUID sellerId, UUID listingId, @Nullable UUID buyerId, @Nullable Long agreedPrice,
			@Nullable UUID idempotencyKey) {
		ListingSnapshot listing = OfferService.existingListing(listings, listingId);
		requireOwner(sellerId, listing);
		TradeTimings timings = transitions.timings();
		UUID holder = listing.reservedTransactionId();
		if (ListingSnapshot.RESERVED.equals(listing.status()) && holder != null) {
			return markHeldSale(sellerId, holder, buyerId, idempotencyKey, timings);
		}
		requireActive(listing);
		if (buyerId == null) {
			throw new UnprocessableRequestException(ErrorCodes.NOT_A_CHAT_PARTNER,
					"Choose the chat partner the item was sold to.");
		}
		requireEligibleBuyer(listing, buyerId);
		Instant now = transitions.now();
		effects.rejectOpenOffers(listingId, null, SystemClosure.LISTING_TAKEN, now);
		Transaction.Created created = Transaction.markSold(deal(listing, buyerId), priceOf(listing, agreedPrice), now,
				timings);
		Transaction sale = recordNewDeal(created, idempotencyKey);
		reservations.markSoldToChatPartner(listingId);
		events.accepted(sale);
		events.saleMarked(sale, timings);
		return sale;
	}

	/**
	 * UC-TX-08 A6: the buyer denies a sale marked to them; CANCELLED with BUYER_DENIED,
	 * no penalty, listing ACTIVE again.
	 */
	@Transactional
	public Transaction denySale(UUID buyerId, UUID transactionId, @Nullable Long version,
			@Nullable UUID idempotencyKey) {
		Transaction transaction = transitions.lockForParty(transactionId, buyerId, version);
		Instant now = transitions.now();
		HistoryEntry entry = transaction.denySale(buyerId, now, transitions.timings());
		transitions.record(transaction, entry, idempotencyKey);
		events.saleDenied(transaction);
		effects.ended(transaction, now);
		return transaction;
	}

	private Transaction markHeldSale(UUID sellerId, UUID holderId, @Nullable UUID buyerId,
			@Nullable UUID idempotencyKey, TradeTimings timings) {
		Transaction transaction = transitions.lockForParty(holderId, sellerId, null);
		if (buyerId != null && !buyerId.equals(transaction.getBuyerId())) {
			throw OfferService.listingAlreadyReserved();
		}
		Instant now = transitions.now();
		HistoryEntry entry = transaction.markSoldToBuyer(sellerId, now, timings);
		transitions.record(transaction, entry, idempotencyKey);
		reservations.completeReservedSale(transaction.getListingId(), transaction.getId());
		events.saleMarked(transaction, timings);
		if (transaction.getStatus() == TransactionStatus.COMPLETED) {
			effects.completed(transaction, now);
		}
		return transaction;
	}

	private ListingSnapshot ownedActiveListing(UUID sellerId, UUID listingId) {
		ListingSnapshot listing = OfferService.existingListing(listings, listingId);
		requireOwner(sellerId, listing);
		requireActive(listing);
		return listing;
	}

	private static void requireOwner(UUID sellerId, ListingSnapshot listing) {
		if (!listing.sellerId().equals(sellerId)) {
			throw new ResourceNotFoundException(ErrorCodes.LISTING_NOT_FOUND, "Listing not found.");
		}
	}

	private static void requireActive(ListingSnapshot listing) {
		if (ListingSnapshot.RESERVED.equals(listing.status())) {
			throw OfferService.listingAlreadyReserved();
		}
		if (!listing.takesNewOffers()) {
			throw new ConflictException(ErrorCodes.INVALID_LISTING_STATE, "This listing is not ACTIVE.");
		}
	}

	/**
	 * UC-LS-05 E4, E5 and FR-TX-05: the buyer is a chat partner about the listing, not
	 * locked, not blocked and past the trading gate.
	 */
	private void requireEligibleBuyer(ListingSnapshot listing, UUID buyerId) {
		if (buyerId.equals(listing.sellerId())) {
			throw new UnprocessableRequestException(ErrorCodes.SELF_ACTION_NOT_ALLOWED,
					"You cannot trade with yourself.");
		}
		if (!chatPartners.isChatPartner(listing.id(), buyerId)) {
			throw new UnprocessableRequestException(ErrorCodes.NOT_A_CHAT_PARTNER,
					"This user has not chatted with you about the listing.");
		}
		if (!standing.isActiveWithVerifiedPhone(buyerId)) {
			throw new ConflictException(ErrorCodes.COUNTERPART_UNAVAILABLE, "This user can no longer trade.");
		}
		if (blocks.isBlockedEitherWay(listing.sellerId(), buyerId)) {
			throw new OperationNotAllowedException(ErrorCodes.CONTACT_NOT_ALLOWED, "You cannot contact this user.");
		}
		tradingGate.requireOpen(buyerId);
	}

	private Transaction recordNewDeal(Transaction.Created created, @Nullable UUID idempotencyKey) {
		try {
			return transitions.recordNew(created, idempotencyKey);
		}
		catch (DataIntegrityViolationException ex) {
			throw OfferService.listingAlreadyReserved();
		}
	}

	private static NewDeal deal(ListingSnapshot listing, UUID buyerId) {
		return new NewDeal(listing.id(), listing.sellerId(), buyerId, listing.priceVnd());
	}

	private static long priceOf(ListingSnapshot listing, @Nullable Long agreedPrice) {
		return agreedPrice == null ? listing.priceVnd() : agreedPrice;
	}

}

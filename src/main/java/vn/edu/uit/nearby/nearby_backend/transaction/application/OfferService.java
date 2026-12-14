package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.areaverification.InteractionRange;
import vn.edu.uit.nearby.nearby_backend.identity.TradingGate;
import vn.edu.uit.nearby.nearby_backend.identity.UserBlocks;
import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.ListingSnapshot;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.HistoryEntry;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.OfferTerms;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction.NewDeal;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository;

/**
 * UC-TX-01 make an offer, UC-TX-03 accept or reject it, UC-TX-04 withdraw it.
 */
@Service
public class OfferService {

	private final TransactionRepository transactions;

	private final TransactionTransitions transitions;

	private final TransactionEffects effects;

	private final TradeEvents events;

	private final ListingLookup listings;

	private final TradingGate tradingGate;

	private final InteractionRange range;

	private final UserBlocks blocks;

	private final ListingSerialised serialised;

	OfferService(TransactionRepository transactions, TransactionTransitions transitions, TransactionEffects effects,
			TradeEvents events, ListingLookup listings, TradingGate tradingGate, InteractionRange range,
			UserBlocks blocks, ListingSerialised serialised) {
		this.serialised = serialised;
		this.transactions = transactions;
		this.transitions = transitions;
		this.effects = effects;
		this.events = events;
		this.listings = listings;
		this.tradingGate = tradingGate;
		this.range = range;
		this.blocks = blocks;
	}

	/**
	 * UC-TX-01: an OFFERED transaction at a fixed price (FR-TX-01). The conversation and
	 * the system message follow from {@code OfferCreated} in the chat module.
	 */
	@Transactional
	public Transaction offer(UUID buyerId, UUID listingId, long price, @Nullable String note,
			@Nullable UUID idempotencyKey) {
		tradingGate.requireOpen(buyerId);
		ListingSnapshot listing = existingListing(listings, listingId);
		if (listing.sellerId().equals(buyerId)) {
			throw new UnprocessableRequestException(ErrorCodes.SELF_ACTION_NOT_ALLOWED,
					"You cannot make an offer on your own listing.");
		}
		requireTakesOffers(listing);
		range.requireWithinRange(buyerId, listing.publicPoint());
		if (blocks.isBlockedEitherWay(buyerId, listing.sellerId())) {
			throw new OperationNotAllowedException(ErrorCodes.CONTACT_NOT_ALLOWED, "You cannot contact this user.");
		}
		transactions.findByListingAndBuyer(listingId, buyerId, TransactionStatus.openStatuses()).ifPresent(open -> {
			throw offerAlreadyOpen(open.getId());
		});
		OfferTerms terms = OfferTerms.of(price, note, listing.priceVnd(), listing.acceptOffers());
		Transaction.Created created = Transaction.offer(
				new NewDeal(listingId, listing.sellerId(), buyerId, listing.priceVnd()), terms, transitions.now(),
				transitions.timings());
		Transaction offer;
		try {
			offer = transitions.recordNew(created, idempotencyKey);
		}
		catch (DataIntegrityViolationException ex) {
			throw offerAlreadyOpen(null);
		}
		events.offerCreated(offer);
		return offer;
	}

	/**
	 * UC-TX-03 accept (FR-TX-03, FR-TX-06): one ACCEPTED transaction per listing; a
	 * second accept at the same time is 409 {@code LISTING_ALREADY_RESERVED}.
	 */
	public Transaction accept(UUID sellerId, UUID transactionId, @Nullable Long version,
			@Nullable UUID idempotencyKey) {
		UUID listingId = transactions.findListingId(transactionId).orElseThrow(TransactionTransitions::notFound);
		return serialised.run(listingId, () -> acceptHeld(sellerId, transactionId, listingId, version, idempotencyKey));
	}

	private Transaction acceptHeld(UUID sellerId, UUID transactionId, UUID listingId, @Nullable Long version,
			@Nullable UUID idempotencyKey) {
		Transaction transaction = transitions.lockForParty(transactionId, sellerId, version);
		ListingSnapshot listing = existingListing(listings, listingId);
		if (ListingSnapshot.RESERVED.equals(listing.status()) || "SOLD".equals(listing.status())) {
			throw listingAlreadyReserved();
		}
		requireTakesOffers(listing);
		Instant now = transitions.now();
		HistoryEntry entry = transaction.accept(sellerId, now, transitions.timings());
		try {
			transitions.record(transaction, entry, idempotencyKey);
		}
		catch (DataIntegrityViolationException ex) {
			throw listingAlreadyReserved();
		}
		effects.accepted(transaction, now);
		return transaction;
	}

	/**
	 * UC-TX-03 reject.
	 */
	@Transactional
	public Transaction reject(UUID sellerId, UUID transactionId, @Nullable Long version, @Nullable String reason,
			@Nullable UUID idempotencyKey) {
		Transaction transaction = transitions.lockForParty(transactionId, sellerId, version);
		HistoryEntry entry = transaction.reject(sellerId, reason, transitions.now());
		transitions.record(transaction, entry, idempotencyKey);
		events.offerRejected(transaction, null);
		return transaction;
	}

	/**
	 * UC-TX-04 (FR-TX-04).
	 */
	@Transactional
	public Transaction withdraw(UUID buyerId, UUID transactionId, @Nullable Long version,
			@Nullable UUID idempotencyKey) {
		Transaction transaction = transitions.lockForParty(transactionId, buyerId, version);
		HistoryEntry entry = transaction.withdraw(buyerId, transitions.now());
		transitions.record(transaction, entry, idempotencyKey);
		events.offerWithdrawn(transaction);
		return transaction;
	}

	private void requireTakesOffers(ListingSnapshot listing) {
		if (!listing.takesNewOffers()) {
			throw new ConflictException(ErrorCodes.LISTING_NOT_AVAILABLE, "This listing is not available.",
					Map.of("listingStatus", listing.status()));
		}
		if (!range.allowsNewContacts(listing.areaId())) {
			throw new ConflictException(ErrorCodes.LISTING_AREA_EXPIRED,
					"The seller's area of this listing has expired.");
		}
	}

	static ListingSnapshot existingListing(ListingLookup listings, UUID listingId) {
		return listings.find(listingId)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.LISTING_NOT_FOUND, "Listing not found."));
	}

	static ConflictException listingAlreadyReserved() {
		return new ConflictException(ErrorCodes.LISTING_ALREADY_RESERVED,
				"Another transaction already holds this listing.");
	}

	private static ConflictException offerAlreadyOpen(@Nullable UUID transactionId) {
		return new ConflictException(ErrorCodes.OFFER_ALREADY_OPEN, "You already have an open offer on this listing.",
				transactionId == null ? Map.of() : Map.of("transactionId", transactionId));
	}

	static List<TransactionStatus> open() {
		return List.copyOf(TransactionStatus.openStatuses());
	}

}

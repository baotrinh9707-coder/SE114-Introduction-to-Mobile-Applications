package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.areaverification.AreaRemovalBlocker;
import vn.edu.uit.nearby.nearby_backend.identity.AccountDeletionBlocker;
import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.OpenOfferCounts;
import vn.edu.uit.nearby.nearby_backend.listing.OpenTransactionCheck;
import vn.edu.uit.nearby.nearby_backend.listing.SellerTradeHistory;
import vn.edu.uit.nearby.nearby_backend.transaction.CompletedCounts;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionPaymentStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.PaymentMethod;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository.OfferCount;

/**
 * The transaction module's answers to other modules: the SPIs Listing, Area and Identity
 * defined (registers LS-W1, LS-W2, LS-W6, AR-W1, ID-W3) and the facades Payment, Chat and
 * Reputation call; Moderation's hold is {@code TransactionHoldService}. Every method
 * joins the caller's database transaction.
 */
@Service
@Transactional
public class TransactionModuleApi implements OpenTransactionCheck, SellerTradeHistory, OpenOfferCounts,
		AreaRemovalBlocker, AccountDeletionBlocker, TransactionLookup, TransactionPaymentStatus {

	/**
	 * {@code ACCOUNT_DELETION_BLOCKED} blocker codes (FR-ID-16).
	 */
	static final String OPEN_OFFERS = "OPEN_OFFERS";

	static final String ACCEPTED_TRANSACTIONS = "ACCEPTED_TRANSACTIONS";

	private static final Set<String> PAYMENT_STATES = Set.of(Transaction.NO_PAYMENT, "QR_ISSUED", "CONFIRMED_BY_SELLER",
			"VOIDED", "PENDING", Transaction.MONEY_HELD, "FAILED", "EXPIRED", "RELEASED", "REFUND_PENDING", "REFUNDED",
			"REFUND_FAILED");

	private final TransactionRepository transactions;

	private final TransactionTransitions transitions;

	private final ListingLookup listings;

	TransactionModuleApi(TransactionRepository transactions, TransactionTransitions transitions,
			ListingLookup listings) {
		this.transactions = transactions;
		this.transitions = transitions;
		this.listings = listings;
	}

	/**
	 * LS-W2 (FR-LS-08): a listing with an OFFERED or ACCEPTED transaction cannot be
	 * deleted.
	 */
	@Override
	@Transactional(readOnly = true)
	public Optional<UUID> findOpenTransaction(UUID listingId) {
		return transactions.findIdsByListing(listingId, TransactionStatus.openStatuses()).stream().findFirst();
	}

	/**
	 * LS-W1 (FR-LS-04, BR-07): the daily posting limit ends with the seller's first
	 * completed sale.
	 */
	@Override
	@Transactional(readOnly = true)
	public boolean hasCompletedTransaction(UUID sellerId) {
		return transactions.existsBySellerIdAndStatus(sellerId, TransactionStatus.COMPLETED);
	}

	/**
	 * LS-W6 (FR-LS-11): OFFERED transactions per listing.
	 */
	@Override
	@Transactional(readOnly = true)
	public Map<UUID, Integer> countOpenOffers(Collection<UUID> listingIds) {
		if (listingIds.isEmpty()) {
			return Map.of();
		}
		return transactions.countOffersByListing(listingIds)
			.stream()
			.collect(Collectors.toMap(OfferCount::getListingId, count -> Math.toIntExact(count.getOffers())));
	}

	/**
	 * AR-W1 (FR-AR-07): the seller's listings of this area that have an OFFERED or
	 * ACCEPTED transaction.
	 */
	@Override
	@Transactional(readOnly = true)
	public List<UUID> listingsWithOpenTransactions(UUID userId, UUID areaId) {
		List<UUID> listingIds = transactions.findListingIdsBySeller(userId, TransactionStatus.openStatuses());
		if (listingIds.isEmpty()) {
			return List.of();
		}
		return listings.findAll(listingIds)
			.values()
			.stream()
			.filter(listing -> areaId.equals(listing.areaId()))
			.map(listing -> listing.id())
			.sorted()
			.toList();
	}

	/**
	 * ID-W3 (FR-ID-16), the transaction part: open offers and ACCEPTED transactions, as
	 * buyer or seller, block the deletion. Payment adds held money and pending payouts.
	 */
	@Override
	@Transactional(readOnly = true)
	public List<String> pendingObligations(UUID userId) {
		List<String> obligations = new ArrayList<>();
		if (transactions.countByPartyAndStatus(userId, TransactionStatus.OFFERED) > 0) {
			obligations.add(OPEN_OFFERS);
		}
		if (transactions.countByPartyAndStatus(userId, TransactionStatus.ACCEPTED) > 0) {
			obligations.add(ACCEPTED_TRANSACTIONS);
		}
		return obligations;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<TransactionSnapshot> find(UUID transactionId) {
		return transactions.findById(transactionId).map(TransactionModuleApi::snapshotOf);
	}

	@Override
	@Transactional(readOnly = true)
	public List<TransactionSnapshot> recentOf(UUID userId, int limit) {
		return transactions.findRecentOfParty(userId, PageRequest.ofSize(limit))
			.stream()
			.map(TransactionModuleApi::snapshotOf)
			.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public long completedCount(UUID userId) {
		return transactions.countByPartyAndStatus(userId, TransactionStatus.COMPLETED);
	}

	@Override
	@Transactional(readOnly = true)
	public CompletedCounts completedCounts(UUID userId) {
		return new CompletedCounts(transactions.countByBuyerIdAndStatus(userId, TransactionStatus.COMPLETED),
				transactions.countBySellerIdAndStatus(userId, TransactionStatus.COMPLETED));
	}

	@Override
	public void record(UUID transactionId, String paymentStatus) {
		if (!PAYMENT_STATES.contains(paymentStatus)) {
			throw new IllegalArgumentException("Unknown payment status " + paymentStatus);
		}
		Transaction transaction = transitions.lock(transactionId);
		transaction.recordPaymentStatus(paymentStatus, transitions.now());
		transactions.save(transaction);
	}

	@Override
	public long recordMethod(UUID transactionId, UUID buyerId, String paymentMethod, long expectedVersion) {
		Transaction transaction = transitions.lockForParty(transactionId, buyerId, expectedVersion);
		transitions.record(transaction,
				transaction.choosePaymentMethod(buyerId, PaymentMethod.valueOf(paymentMethod), transitions.now()),
				null);
		return transaction.getVersion();
	}

	private static TransactionSnapshot snapshotOf(Transaction t) {
		return new TransactionSnapshot(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getStatus().name(), t.getListPrice(), t.getCurrentPrice(), t.getPaymentMethod().name(),
				t.getPaymentStatus(), t.isOnHold(), t.getVersion(), t.getCompletedAt(), t.isAutoConfirmed(),
				t.getCancelledAt());
	}

}

package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.listing.ListingLookup;
import vn.edu.uit.nearby.nearby_backend.listing.ListingSnapshot;
import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeActions;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.AppointmentRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionHistoryRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionHistoryRepository.StoredHistory;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionListRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository;

/**
 * UC-TX-11 (FR-TX-14): the caller's buy and sell history (A21) and one transaction with
 * its timeline and meetings (A22). Only the two parties see a transaction.
 */
@Service
@Transactional(readOnly = true)
public class TransactionQueries {

	private final TransactionRepository transactions;

	private final TransactionListRepository list;

	private final TransactionHistoryRepository history;

	private final AppointmentRepository appointments;

	private final ListingLookup listings;

	private final TradeParameters parameters;

	private final Clock clock;

	TransactionQueries(TransactionRepository transactions, TransactionListRepository list,
			TransactionHistoryRepository history, AppointmentRepository appointments, ListingLookup listings,
			TradeParameters parameters, Clock clock) {
		this.parameters = parameters;
		this.clock = clock;
		this.transactions = transactions;
		this.list = list;
		this.history = history;
		this.appointments = appointments;
		this.listings = listings;
	}

	public CursorPage<TransactionSummary> list(UUID userId, @Nullable TradeRole role,
			Collection<TransactionStatus> statuses, @Nullable String cursor, @Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		List<UUID> ids = list.pageOf(userId, role, statuses, Cursor.decode(cursor).orElse(null), limit + 1);
		Map<UUID, Transaction> byId = transactions.findAllById(ids)
			.stream()
			.collect(Collectors.toMap(Transaction::getId, Function.identity()));
		List<Transaction> page = ids.stream().map(byId::get).toList();
		Map<UUID, ListingSnapshot> listingsById = listings
			.findAll(page.stream().map(Transaction::getListingId).distinct().toList());
		return CursorPage.of(page, limit, t -> new Cursor(t.getCreatedAt(), t.getId()))
			.map(t -> summaryOf(t, userId, listingsById.get(t.getListingId())));
	}

	public TransactionDetail detail(UUID userId, UUID transactionId) {
		Transaction transaction = transactions.findById(transactionId).orElseThrow(TransactionTransitions::notFound);
		transaction.roleOf(userId);
		ListingSnapshot listing = listings.find(transaction.getListingId()).orElse(null);
		List<AppointmentView> meetings = appointments.findByTransactionIdOrderByCreatedAtDesc(transactionId)
			.stream()
			.sorted(Comparator.comparing(Appointment::getCreatedAt).reversed())
			.map(AppointmentView::of)
			.toList();
		return new TransactionDetail(summaryOf(transaction, userId, listing), transaction.getListPrice(),
				transaction.getNote(), transaction.getAcceptedAt(), transaction.getSaleMarkedAt(),
				transaction.getSellerConfirmedAt(), transaction.getBuyerConfirmedAt(), transaction.getAutoCompleteAt(),
				transaction.isAutoConfirmed(), transaction.getCompletedAt(),
				transaction.getCancelReason() == null ? null : transaction.getCancelReason().name(),
				transaction.getCancelNote(), transaction.getCancelledBy(), transaction.isLateCancellation(),
				transaction.isOnHold(), transaction.getVersion(), meetings, history.historyOf(transactionId),
				TradeActions.available(transaction, transaction.roleOf(userId), clock.instant(), parameters.timings()));
	}

	private static TransactionSummary summaryOf(Transaction t, UUID userId, @Nullable ListingSnapshot listing) {
		TradeRole role = t.roleOf(userId);
		return new TransactionSummary(t.getId(), t.getListingId(), listing == null ? null : listing.title(),
				listing == null ? null : listing.coverThumbnailUrl(), role, t.counterpartOf(userId), t.getStatus(),
				t.getOrigin().name(), t.getCurrentPrice(), t.getPaymentMethod().name(), t.getPaymentStatus(),
				t.getExpiresAt(), t.getCreatedAt(), t.getUpdatedAt());
	}

	/**
	 * One row of A21.
	 */
	public record TransactionSummary(UUID id, UUID listingId, @Nullable String listingTitle,
			@Nullable String coverThumbnailUrl, TradeRole role, UUID counterpartId, TransactionStatus status,
			String origin, long price, String paymentMethod, String paymentStatus, @Nullable Instant expiresAt,
			Instant createdAt, Instant updatedAt) {

	}

	/**
	 * A22: the transaction, its meetings (newest first), its timeline (oldest first) and
	 * the commands the caller may send now ({@code TradeActions}).
	 */
	public record TransactionDetail(TransactionSummary summary, long listPrice, @Nullable String note,
			@Nullable Instant acceptedAt, @Nullable Instant saleMarkedAt, @Nullable Instant sellerConfirmedAt,
			@Nullable Instant buyerConfirmedAt, @Nullable Instant autoCompleteAt, boolean autoConfirmed,
			@Nullable Instant completedAt, @Nullable String cancelReasonCode, @Nullable String cancelNote,
			@Nullable UUID cancelledBy, boolean lateCancellation, boolean onHold, long version,
			List<AppointmentView> appointments, List<StoredHistory> timeline, List<String> actions) {

	}

	/**
	 * A meeting as both parties see it (BR-05: the point is visible to them only).
	 */
	public record AppointmentView(UUID id, UUID proposedBy, Instant meetAt, String placeName, @Nullable GeoPoint place,
			@Nullable String note, String status, @Nullable Instant respondedAt, @Nullable UUID cancelledBy,
			@Nullable UUID noShowReportedBy, @Nullable UUID noShowReportedUserId, @Nullable Instant contestDeadlineAt,
			long version) {

		public static AppointmentView of(Appointment a) {
			return new AppointmentView(a.getId(), a.getProposedBy(), a.getMeetAt(), a.getPlaceName(), a.placePoint(),
					a.getNote(), a.getStatus().name(), a.getRespondedAt(), a.getCancelledBy(), a.getNoShowReportedBy(),
					a.getNoShowReportedUserId(), a.getContestDeadlineAt(), a.getVersion());
		}

	}

}

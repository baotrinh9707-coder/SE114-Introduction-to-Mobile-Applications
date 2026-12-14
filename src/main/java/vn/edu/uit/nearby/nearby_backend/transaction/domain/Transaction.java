package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.transaction.DisputeSettlement;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

/**
 * A purchase or give-away between a buyer and a seller (SRS 3.6). Every status change is
 * a method here that checks the row of {@code tab:sm-tx}, changes the state and returns
 * the history row to store in the same commit (FR-TX-13); {@code version} guards
 * concurrent commands.
 *
 * <p>
 * Timers: an OFFERED transaction expires {@code offer.ttl_hours} after creation; an
 * ACCEPTED one {@code trade.accepted_ttl_days} after acceptance unless a party confirmed.
 * The first confirmation starts the {@code trade.auto_confirm_hours} countdown and ends
 * the expiry. A hold (an open dispute) stops both, and the resume moves them by the time
 * spent on hold (FR-TX-09).
 */
@Getter
@Entity
@Table(name = "transactions")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Transaction {

	/**
	 * {@code payment_status} when no payment exists; the other values belong to the
	 * payment module.
	 */
	public static final String NO_PAYMENT = "NONE";

	/**
	 * The payment state in which the platform holds the buyer's money (FR-PM-04).
	 */
	public static final String MONEY_HELD = "SUCCEEDED_HELD";

	public static final int MAX_CANCEL_NOTE_LENGTH = 200;

	/**
	 * The cancellation cause of a dispute decided for the buyer; Payment refunds with
	 * reason DISPUTE_UPHELD.
	 */
	public static final String DISPUTE_CAUSE = "DISPUTE";

	private static final int MAX_HISTORY_REASON_LENGTH = 200;

	@Id
	private UUID id;

	@Column(name = "listing_id", nullable = false, updatable = false)
	private UUID listingId;

	@Column(name = "buyer_id", nullable = false, updatable = false)
	private UUID buyerId;

	@Column(name = "seller_id", nullable = false, updatable = false)
	private UUID sellerId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private TransactionOrigin origin;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private TransactionStatus status;

	@Column(name = "list_price", nullable = false, updatable = false)
	private long listPrice;

	@Column(name = "current_price", nullable = false)
	private long currentPrice;

	private @Nullable String note;

	@Enumerated(EnumType.STRING)
	@Column(name = "payment_method", nullable = false)
	private PaymentMethod paymentMethod;

	@Column(name = "payment_status", nullable = false)
	private String paymentStatus;

	@Column(name = "accepted_at")
	private @Nullable Instant acceptedAt;

	@Column(name = "sale_marked_at")
	private @Nullable Instant saleMarkedAt;

	@Column(name = "seller_confirmed_at")
	private @Nullable Instant sellerConfirmedAt;

	@Column(name = "buyer_confirmed_at")
	private @Nullable Instant buyerConfirmedAt;

	@Column(name = "auto_complete_at")
	private @Nullable Instant autoCompleteAt;

	@Column(name = "auto_confirmed", nullable = false)
	private boolean autoConfirmed;

	@Column(name = "completed_at")
	private @Nullable Instant completedAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "cancel_reason_code")
	private @Nullable CancelReason cancelReason;

	@Column(name = "cancel_note")
	private @Nullable String cancelNote;

	@Column(name = "cancelled_by")
	private @Nullable UUID cancelledBy;

	@Column(name = "cancelled_at")
	private @Nullable Instant cancelledAt;

	@Column(name = "late_cancellation", nullable = false)
	private boolean lateCancellation;

	@Column(name = "on_hold", nullable = false)
	private boolean onHold;

	@Column(name = "hold_started_at")
	private @Nullable Instant holdStartedAt;

	@Column(name = "expires_at")
	private @Nullable Instant expiresAt;

	@Column(name = "gps_confirmed", nullable = false)
	private boolean gpsConfirmed;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	private Transaction(NewDeal deal, TransactionOrigin origin, TransactionStatus status, long price, Instant now) {
		if (deal.buyerId().equals(deal.sellerId())) {
			throw new UnprocessableRequestException(ErrorCodes.SELF_ACTION_NOT_ALLOWED,
					"You cannot trade on your own listing.");
		}
		this.id = UUID.randomUUID();
		this.listingId = deal.listingId();
		this.buyerId = deal.buyerId();
		this.sellerId = deal.sellerId();
		this.origin = origin;
		this.status = status;
		this.listPrice = deal.listPrice();
		this.currentPrice = price;
		this.paymentMethod = PaymentMethod.CASH;
		this.paymentStatus = NO_PAYMENT;
		this.createdAt = truncated(now);
		this.updatedAt = this.createdAt;
	}

	/**
	 * UC-TX-01: an OFFERED transaction at a fixed price, open for
	 * {@code offer.ttl_hours}. The gate, range, block, listing state and open-offer
	 * checks happen before.
	 */
	public static Created offer(NewDeal deal, OfferTerms terms, Instant now, TradeTimings timings) {
		Transaction offer = new Transaction(deal, TransactionOrigin.OFFER, TransactionStatus.OFFERED, terms.price(),
				now);
		offer.note = terms.note();
		offer.expiresAt = truncated(now.plus(timings.offerTtl()));
		return new Created(offer,
				offer.entry(null, TransactionAction.OFFER, offer.currentPrice, Actor.user(deal.buyerId()), null));
	}

	/**
	 * UC-TX-05: the seller reserves the listing for a chat partner at the agreed price;
	 * the transaction starts ACCEPTED.
	 */
	public static Created reserve(NewDeal deal, long agreedPrice, Instant now, TradeTimings timings) {
		requireDealPrice(agreedPrice, deal.listPrice());
		Transaction reservation = new Transaction(deal, TransactionOrigin.RESERVATION, TransactionStatus.ACCEPTED,
				agreedPrice, now);
		reservation.startAcceptedPeriod(now, timings);
		return new Created(reservation,
				reservation.entry(null, TransactionAction.RESERVE, agreedPrice, Actor.user(deal.sellerId()), null));
	}

	/**
	 * UC-LS-05 branch B: the seller marks the listing sold to a chat partner. The
	 * transaction starts ACCEPTED with the seller's handover confirmation, which opens
	 * the buyer's {@code trade.sale_deny_hours} window and the auto-complete countdown.
	 */
	public static Created markSold(NewDeal deal, long agreedPrice, Instant now, TradeTimings timings) {
		requireDealPrice(agreedPrice, deal.listPrice());
		Transaction sale = new Transaction(deal, TransactionOrigin.MARK_SOLD, TransactionStatus.ACCEPTED, agreedPrice,
				now);
		sale.acceptedAt = sale.createdAt;
		sale.saleMarkedAt = sale.createdAt;
		sale.recordFirstConfirmation(now, timings);
		sale.sellerConfirmedAt = sale.createdAt;
		return new Created(sale,
				sale.entry(null, TransactionAction.MARK_SOLD, agreedPrice, Actor.user(deal.sellerId()), null));
	}

	/**
	 * The role of the user in this transaction.
	 * @throws ResourceNotFoundException {@code TRANSACTION_NOT_FOUND} for anyone else, so
	 * a stranger cannot learn that the transaction exists (FR-ID-18)
	 */
	public TradeRole roleOf(UUID userId) {
		if (buyerId.equals(userId)) {
			return TradeRole.BUYER;
		}
		if (sellerId.equals(userId)) {
			return TradeRole.SELLER;
		}
		throw notFound();
	}

	public UUID counterpartOf(UUID userId) {
		return roleOf(userId) == TradeRole.BUYER ? sellerId : buyerId;
	}

	/**
	 * @throws ConflictException {@code VERSION_CONFLICT} when the client acted on an
	 * older version (FR-TX-13)
	 */
	public void requireVersion(long expectedVersion) {
		if (version != expectedVersion) {
			throw new ConflictException(ErrorCodes.VERSION_CONFLICT,
					"The transaction was changed by another request; reload and retry.",
					Map.of("currentVersion", version));
		}
	}

	/**
	 * UC-TX-03 accept: OFFERED and not yet expired, by the seller. The caller reserves
	 * the listing and rejects the competing offers in the same commit.
	 */
	public HistoryEntry accept(UUID sellerUserId, Instant now, TradeTimings timings) {
		requireRole(sellerUserId, TradeRole.SELLER);
		requireLiveOffer(now);
		startAcceptedPeriod(now, timings);
		return moveTo(TransactionStatus.ACCEPTED, TransactionAction.ACCEPT, currentPrice, Actor.user(sellerUserId),
				null, now);
	}

	/**
	 * UC-TX-03 reject, by the seller, with an optional reason.
	 */
	public HistoryEntry reject(UUID sellerUserId, @Nullable String reason, Instant now) {
		requireRole(sellerUserId, TradeRole.SELLER);
		requireOffered();
		expiresAt = null;
		return moveTo(TransactionStatus.REJECTED, TransactionAction.REJECT, null, Actor.user(sellerUserId), reason,
				now);
	}

	/**
	 * UC-TX-04: the buyer withdraws an OFFERED transaction.
	 */
	public HistoryEntry withdraw(UUID buyerUserId, Instant now) {
		requireRole(buyerUserId, TradeRole.BUYER);
		if (status == TransactionStatus.ACCEPTED) {
			throw new ConflictException(ErrorCodes.TRANSACTION_ALREADY_ACCEPTED,
					"The offer was already accepted; cancel the transaction instead.");
		}
		requireOffered();
		expiresAt = null;
		return moveTo(TransactionStatus.WITHDRAWN, TransactionAction.WITHDRAW, null, Actor.user(buyerUserId), null,
				now);
	}

	/**
	 * UC-LS-05 branch A: the seller marks the listing sold to the buyer of this ACCEPTED
	 * transaction. It counts as the handover confirmation.
	 */
	public HistoryEntry markSoldToBuyer(UUID sellerUserId, Instant now, TradeTimings timings) {
		requireRole(sellerUserId, TradeRole.SELLER);
		requireAcceptedAndNotHeld();
		TransactionStatus from = status;
		saleMarkedAt = truncated(now);
		if (sellerConfirmedAt == null) {
			confirm(TradeRole.SELLER, now, timings);
		}
		return recorded(from, TransactionAction.MARK_SOLD, currentPrice, Actor.user(sellerUserId), null, now);
	}

	/**
	 * UC-TX-07: the seller confirms the handover. Confirming twice changes nothing and
	 * returns empty (FR-TX-08). The second party's confirmation completes the
	 * transaction.
	 */
	public Optional<HistoryEntry> confirmHandover(UUID sellerUserId, Instant now, TradeTimings timings) {
		requireRole(sellerUserId, TradeRole.SELLER);
		return confirmBy(TradeRole.SELLER, TransactionAction.CONFIRM_HANDOVER, sellerUserId, now, timings);
	}

	/**
	 * UC-TX-08: the buyer confirms receipt. Confirming twice changes nothing and returns
	 * empty (FR-TX-08).
	 */
	public Optional<HistoryEntry> confirmReceipt(UUID buyerUserId, Instant now, TradeTimings timings) {
		requireRole(buyerUserId, TradeRole.BUYER);
		return confirmBy(TradeRole.BUYER, TransactionAction.CONFIRM_RECEIPT, buyerUserId, now, timings);
	}

	/**
	 * UC-TX-08 A6: the buyer denies a sale marked to them within
	 * {@code trade.sale_deny_hours}; the transaction is CANCELLED with BUYER_DENIED and
	 * no penalty.
	 */
	public HistoryEntry denySale(UUID buyerUserId, Instant now, TradeTimings timings) {
		requireRole(buyerUserId, TradeRole.BUYER);
		requireAcceptedAndNotHeld();
		Instant markedAt = saleMarkedAt;
		if (markedAt == null || buyerConfirmedAt != null || !now.isBefore(markedAt.plus(timings.saleDenyWindow()))) {
			throw new ConflictException(ErrorCodes.SALE_DENY_WINDOW_CLOSED, "The sale can no longer be denied.");
		}
		closeAsCancelled(CancelReason.BUYER_DENIED, null, buyerUserId, now);
		return moveTo(TransactionStatus.CANCELLED, TransactionAction.DENY_SALE, null, Actor.user(buyerUserId),
				CancelReason.BUYER_DENIED.name(), now);
	}

	/**
	 * UC-TX-09: a party cancels an ACCEPTED transaction before any confirmation.
	 * @param confirmedMeetingAt the time of the CONFIRMED appointment, if any, to decide
	 * whether the cancellation is late ({@code trade.late_cancel_hours}, BR-13)
	 * @throws InvalidRequestException {@code VALIDATION_FAILED} without a reason, or with
	 * BUYER_DENIED, which only the system sets
	 */
	public HistoryEntry cancel(UUID userId, @Nullable CancelReason reason, @Nullable String note,
			@Nullable Instant confirmedMeetingAt, Instant now, TradeTimings timings) {
		roleOf(userId);
		if (reason == null || !reason.isUserSelectable()) {
			throw InvalidRequestException.invalidField("reasonCode", "must be one of CHANGED_MIND, ITEM_UNAVAILABLE, "
					+ "PRICE_DISAGREEMENT, COUNTERPART_NO_SHOW, OTHER");
		}
		requireAcceptedAndNotHeld();
		if (hasConfirmation()) {
			throw new ConflictException(ErrorCodes.CONFIRMATION_RECORDED,
					"A confirmation is already recorded; report a problem instead of cancelling.");
		}
		lateCancellation = confirmedMeetingAt != null
				&& !confirmedMeetingAt.minus(timings.lateCancelWindow()).isAfter(now);
		closeAsCancelled(reason, note, userId, now);
		return moveTo(TransactionStatus.CANCELLED, TransactionAction.CANCEL, null, Actor.user(userId), reason.name(),
				now);
	}

	/**
	 * The system closes an open transaction ({@code tab:sm-tx}): OFFERED becomes
	 * REJECTED, ACCEPTED becomes CANCELLED (reason OTHER, the cause as note). A final
	 * transaction, or an ACCEPTED one for {@link SystemClosure#LISTING_TAKEN}, stays as
	 * it is and the result is empty, so a repeated event changes nothing.
	 */
	public Optional<HistoryEntry> closeBySystem(SystemClosure cause, Instant now) {
		if (status == TransactionStatus.OFFERED) {
			expiresAt = null;
			return Optional.of(moveTo(TransactionStatus.REJECTED, TransactionAction.REJECT, null, Actor.system(),
					cause.name(), now));
		}
		if (status == TransactionStatus.ACCEPTED && cause != SystemClosure.LISTING_TAKEN) {
			closeAsCancelled(CancelReason.OTHER, cause.name(), null, now);
			return Optional.of(moveTo(TransactionStatus.CANCELLED, TransactionAction.CANCEL, null, Actor.system(),
					cause.name(), now));
		}
		return Optional.empty();
	}

	/**
	 * UC-SY-02 (FR-TX-12): an OFFERED transaction past {@code offer.ttl_hours}, or an
	 * ACCEPTED one past {@code trade.accepted_ttl_days} without a confirmation, ends.
	 * With the buyer's money held it is CANCELLED so the money is refunded; otherwise
	 * EXPIRED. Nothing happens before the deadline, on hold, or after a final state.
	 */
	public Optional<HistoryEntry> expireIfDue(Instant now) {
		Instant deadline = expiresAt;
		if (!status.isOpen() || onHold || deadline == null || now.isBefore(deadline)) {
			return Optional.empty();
		}
		expiresAt = null;
		if (status == TransactionStatus.ACCEPTED && MONEY_HELD.equals(paymentStatus)) {
			String cause = "ACCEPTED_TTL_WITH_MONEY_HELD";
			closeAsCancelled(CancelReason.OTHER, cause, null, now);
			return Optional
				.of(moveTo(TransactionStatus.CANCELLED, TransactionAction.EXPIRE, null, Actor.system(), cause, now));
		}
		return Optional
			.of(moveTo(TransactionStatus.EXPIRED, TransactionAction.EXPIRE, null, Actor.system(), null, now));
	}

	/**
	 * UC-SY-03 (FR-TX-08): one party confirmed and {@code trade.auto_confirm_hours}
	 * passed without a dispute; the transaction completes with {@code auto_confirmed}.
	 */
	public Optional<HistoryEntry> autoCompleteIfDue(Instant now) {
		Instant due = autoCompleteAt;
		if (status != TransactionStatus.ACCEPTED || onHold || due == null || now.isBefore(due)) {
			return Optional.empty();
		}
		autoConfirmed = true;
		complete(now);
		return Optional.of(recorded(TransactionStatus.ACCEPTED, TransactionAction.AUTO_COMPLETE, currentPrice,
				Actor.system(), null, now));
	}

	/**
	 * FR-TX-09: an open dispute holds an ACCEPTED transaction; the timers stop.
	 * @throws ConflictException {@code DISPUTE_OPEN} when it is already held
	 */
	public HistoryEntry hold(Actor actor, @Nullable String reason, Instant now) {
		requireStatus(TransactionStatus.ACCEPTED);
		if (onHold) {
			throw disputeOpen();
		}
		onHold = true;
		holdStartedAt = truncated(now);
		return moveTo(status, TransactionAction.HOLD, null, actor, reason, now);
	}

	/**
	 * The dispute ended: the timers run again, every deadline moved by the time on hold.
	 * Resuming a transaction that is not held changes nothing.
	 */
	public Optional<HistoryEntry> resume(Actor actor, @Nullable String reason, Instant now) {
		Instant started = holdStartedAt;
		if (!onHold || started == null) {
			return Optional.empty();
		}
		Duration paused = Duration.between(started, now);
		expiresAt = shifted(expiresAt, paused);
		autoCompleteAt = shifted(autoCompleteAt, paused);
		onHold = false;
		holdStartedAt = null;
		return Optional.of(moveTo(status, TransactionAction.RESUME, null, actor, reason, now));
	}

	/**
	 * UC-AD-06 step 7 (register MD-W2): a resolved dispute ends the hold. CANCEL closes
	 * the transaction as CANCELLED with reason OTHER and cause {@value #DISPUTE_CAUSE},
	 * no penalty for anyone; COMPLETE completes it. The history has no dispute action
	 * (dictionary {@code transaction_status_history.action}), so both are written with
	 * their nearest action, CANCEL and RESUME, by the moderator (ADMIN).
	 * @return empty when RESUME finds the transaction not held
	 * @throws ConflictException {@code TRANSACTION_NOT_ACCEPTED} for CANCEL or COMPLETE
	 * unless ACCEPTED
	 */
	public Optional<HistoryEntry> settleDispute(DisputeSettlement settlement, UUID moderatorId, String reason,
			Instant now) {
		Actor moderator = Actor.admin(moderatorId);
		if (settlement == DisputeSettlement.RESUME) {
			return resume(moderator, reason, now);
		}
		requireStatus(TransactionStatus.ACCEPTED);
		onHold = false;
		holdStartedAt = null;
		if (settlement == DisputeSettlement.CANCEL) {
			closeAsCancelled(CancelReason.OTHER, DISPUTE_CAUSE, null, now);
			return Optional.of(moveTo(TransactionStatus.CANCELLED, TransactionAction.CANCEL, null, moderator,
					limited(DISPUTE_CAUSE + ": " + reason, MAX_HISTORY_REASON_LENGTH), now));
		}
		complete(now);
		return Optional.of(recorded(TransactionStatus.ACCEPTED, TransactionAction.RESUME, currentPrice, moderator,
				limited(reason, MAX_HISTORY_REASON_LENGTH), now));
	}

	/**
	 * Keeps the copy of the payment state (data dictionary {@code payment_status}); the
	 * payment module writes it through a facade (DEC-TX-1, D1).
	 */
	public void recordPaymentStatus(String paymentState, Instant now) {
		paymentStatus = Objects.requireNonNull(paymentState, "paymentState");
		updatedAt = truncated(now);
	}

	/**
	 * FR-PM-01: the buyer of an ACCEPTED transaction chooses how to pay; the payment
	 * module has checked the method's own rules.
	 */
	public HistoryEntry choosePaymentMethod(UUID buyerUserId, PaymentMethod method, Instant now) {
		requireRole(buyerUserId, TradeRole.BUYER);
		requireStatus(TransactionStatus.ACCEPTED);
		paymentMethod = Objects.requireNonNull(method, "method");
		return recorded(status, TransactionAction.SET_PAYMENT_METHOD, null, Actor.user(buyerUserId), method.name(),
				now);
	}

	public boolean hasConfirmation() {
		return sellerConfirmedAt != null || buyerConfirmedAt != null;
	}

	public boolean isFree() {
		return listPrice == 0;
	}

	private Optional<HistoryEntry> confirmBy(TradeRole role, TransactionAction action, UUID userId, Instant now,
			TradeTimings timings) {
		requireAcceptedOrAlreadyCompleted();
		if (confirmedBy(role)) {
			return Optional.empty();
		}
		requireAcceptedAndNotHeld();
		confirm(role, now, timings);
		return Optional.of(recorded(TransactionStatus.ACCEPTED, action, currentPrice, Actor.user(userId), null, now));
	}

	private void confirm(TradeRole role, Instant now, TradeTimings timings) {
		boolean first = !hasConfirmation();
		if (role == TradeRole.SELLER) {
			sellerConfirmedAt = truncated(now);
		}
		else {
			buyerConfirmedAt = truncated(now);
		}
		if (first) {
			recordFirstConfirmation(now, timings);
		}
		else {
			complete(now);
		}
	}

	private void recordFirstConfirmation(Instant now, TradeTimings timings) {
		autoCompleteAt = truncated(now.plus(timings.autoConfirmAfter()));
		expiresAt = null;
	}

	private void complete(Instant now) {
		status = TransactionStatus.COMPLETED;
		completedAt = truncated(now);
		autoCompleteAt = null;
		expiresAt = null;
	}

	private boolean confirmedBy(TradeRole role) {
		return (role == TradeRole.SELLER ? sellerConfirmedAt : buyerConfirmedAt) != null;
	}

	private void startAcceptedPeriod(Instant now, TradeTimings timings) {
		acceptedAt = truncated(now);
		expiresAt = truncated(now.plus(timings.acceptedTtl()));
	}

	private void closeAsCancelled(CancelReason reason, @Nullable String cancelNoteText, @Nullable UUID byUser,
			Instant now) {
		cancelReason = reason;
		cancelNote = cancelNoteText == null || cancelNoteText.isBlank() ? null
				: limited(cancelNoteText.strip(), MAX_CANCEL_NOTE_LENGTH);
		cancelledBy = byUser;
		cancelledAt = truncated(now);
		expiresAt = null;
		autoCompleteAt = null;
	}

	private HistoryEntry moveTo(TransactionStatus target, TransactionAction action, @Nullable Long price, Actor actor,
			@Nullable String reason, Instant now) {
		TransactionStatus from = status;
		status = target;
		return recorded(from, action, price, actor, reason, now);
	}

	private HistoryEntry recorded(TransactionStatus from, TransactionAction action, @Nullable Long price, Actor actor,
			@Nullable String reason, Instant now) {
		updatedAt = truncated(now);
		return entry(from, action, price, actor, reason);
	}

	private HistoryEntry entry(@Nullable TransactionStatus from, TransactionAction action, @Nullable Long price,
			Actor actor, @Nullable String reason) {
		return new HistoryEntry(from, status, action, price, actor, reason);
	}

	private void requireRole(UUID userId, TradeRole expected) {
		if (roleOf(userId) != expected) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED,
					"Only the " + expected.name().toLowerCase() + " may do this.");
		}
	}

	private void requireLiveOffer(Instant now) {
		requireOffered();
		Instant deadline = expiresAt;
		if (deadline != null && !now.isBefore(deadline)) {
			throw new ConflictException(ErrorCodes.TRANSACTION_NOT_OFFERED, "The offer has expired.",
					Map.of("status", TransactionStatus.EXPIRED.name()));
		}
	}

	private void requireOffered() {
		if (status != TransactionStatus.OFFERED) {
			throw new ConflictException(ErrorCodes.TRANSACTION_NOT_OFFERED, "The offer is no longer open.",
					Map.of("status", status.name()));
		}
	}

	private void requireAcceptedOrAlreadyCompleted() {
		if (status != TransactionStatus.ACCEPTED && status != TransactionStatus.COMPLETED) {
			throw notAccepted();
		}
	}

	private void requireAcceptedAndNotHeld() {
		requireStatus(TransactionStatus.ACCEPTED);
		if (onHold) {
			throw disputeOpen();
		}
	}

	private void requireStatus(TransactionStatus expected) {
		if (status != expected) {
			throw notAccepted();
		}
	}

	private ConflictException notAccepted() {
		return new ConflictException(ErrorCodes.TRANSACTION_NOT_ACCEPTED, "The transaction is not in progress.",
				Map.of("status", status.name()));
	}

	private static ConflictException disputeOpen() {
		return new ConflictException(ErrorCodes.DISPUTE_OPEN, "A dispute holds this transaction until it is resolved.");
	}

	private static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.TRANSACTION_NOT_FOUND, "Transaction not found.");
	}

	private static void requireDealPrice(long agreedPrice, long listPrice) {
		if (agreedPrice < 0 || (listPrice == 0 && agreedPrice != 0)) {
			throw new UnprocessableRequestException(ErrorCodes.INVALID_OFFER_PRICE,
					listPrice == 0 ? "A free item is given at price 0." : "The price cannot be negative.",
					Map.of("listPrice", listPrice));
		}
	}

	private static @Nullable Instant shifted(@Nullable Instant instant, Duration by) {
		return instant == null ? null : truncated(instant.plus(by));
	}

	private static String limited(String text, int max) {
		return text.length() <= max ? text : text.substring(0, max);
	}

	private static Instant truncated(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MILLIS);
	}

	/**
	 * What a new transaction is about; the listing values are read when it is created.
	 */
	public record NewDeal(UUID listingId, UUID sellerId, UUID buyerId, long listPrice) {

		public NewDeal {
			Objects.requireNonNull(listingId, "listingId");
			Objects.requireNonNull(sellerId, "sellerId");
			Objects.requireNonNull(buyerId, "buyerId");
		}

	}

	/**
	 * A new transaction and its first history row.
	 */
	public record Created(Transaction transaction, HistoryEntry history) {

	}

}

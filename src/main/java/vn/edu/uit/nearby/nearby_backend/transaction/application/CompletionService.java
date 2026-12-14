package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.CancelReason;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.HistoryEntry;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;

/**
 * UC-TX-07 confirm the handover, UC-TX-08 confirm receipt (FR-TX-08) and UC-TX-09 cancel
 * (FR-TX-10).
 */
@Service
@Transactional
public class CompletionService {

	private final TransactionTransitions transitions;

	private final TransactionEffects effects;

	private final TradeEvents events;

	CompletionService(TransactionTransitions transitions, TransactionEffects effects, TradeEvents events) {
		this.transitions = transitions;
		this.effects = effects;
		this.events = events;
	}

	/**
	 * The party confirms its side ({@code side}): the seller the handover, the buyer the
	 * receipt; the other side is 403. A repeated confirmation returns the transaction
	 * unchanged, whatever version it sends (FR-TX-08 "idempotent"). The second
	 * confirmation completes the transaction.
	 */
	public Transaction confirm(UUID userId, TradeRole side, UUID transactionId, @Nullable Long version,
			@Nullable UUID idempotencyKey) {
		Transaction transaction = transitions.lockForParty(transactionId, userId, null);
		TradeRole role = transaction.roleOf(userId);
		if (role != side) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED, side == TradeRole.SELLER
					? "Only the seller confirms the handover." : "Only the buyer confirms receipt.");
		}
		if (alreadyConfirmed(transaction, role)) {
			return transaction;
		}
		if (version != null) {
			transaction.requireVersion(version);
		}
		Instant now = transitions.now();
		Optional<HistoryEntry> entry = role == TradeRole.SELLER
				? transaction.confirmHandover(userId, now, transitions.timings())
				: transaction.confirmReceipt(userId, now, transitions.timings());
		if (entry.isEmpty()) {
			return transaction;
		}
		transitions.record(transaction, entry.get(), idempotencyKey);
		if (role == TradeRole.SELLER) {
			events.handoverConfirmed(transaction);
		}
		else {
			events.receiptConfirmed(transaction);
		}
		if (transaction.getStatus() == TransactionStatus.COMPLETED) {
			effects.completed(transaction, now);
		}
		return transaction;
	}

	/**
	 * UC-TX-09: cancel an ACCEPTED transaction before any confirmation, with a reason;
	 * late when within {@code trade.late_cancel_hours} of the CONFIRMED meeting.
	 */
	public Transaction cancel(UUID userId, UUID transactionId, @Nullable Long version, @Nullable CancelReason reason,
			@Nullable String note, @Nullable UUID idempotencyKey) {
		Transaction transaction = transitions.lockForParty(transactionId, userId, version);
		Instant now = transitions.now();
		HistoryEntry entry = transaction.cancel(userId, reason, note, effects.confirmedMeetingOf(transaction.getId()),
				now, transitions.timings());
		transitions.record(transaction, entry, idempotencyKey);
		effects.ended(transaction, now);
		return transaction;
	}

	private static boolean alreadyConfirmed(Transaction transaction, TradeRole role) {
		return (role == TradeRole.SELLER ? transaction.getSellerConfirmedAt()
				: transaction.getBuyerConfirmedAt()) != null;
	}

}

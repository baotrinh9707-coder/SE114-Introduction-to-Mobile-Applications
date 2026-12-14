package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.HistoryEntry;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeTimings;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionHistoryRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.TransactionRepository;

/**
 * The single transition point of FR-TX-13 (decision D4): commands, jobs and listeners
 * load the transaction locked through here, let the {@link Transaction} change itself,
 * and store the change with its history row here, inside the caller's database
 * transaction; the events the caller publishes go to the outbox in the same commit.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class TransactionTransitions {

	private final TransactionRepository transactions;

	private final TransactionHistoryRepository history;

	private final TradeParameters parameters;

	private final Clock clock;

	TransactionTransitions(TransactionRepository transactions, TransactionHistoryRepository history,
			TradeParameters parameters, Clock clock) {
		this.transactions = transactions;
		this.history = history;
		this.parameters = parameters;
		this.clock = clock;
	}

	public Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MILLIS);
	}

	public TradeTimings timings() {
		return parameters.timings();
	}

	/**
	 * @throws ResourceNotFoundException {@code TRANSACTION_NOT_FOUND}
	 */
	public Transaction lock(UUID transactionId) {
		return transactions.findLockedById(transactionId).orElseThrow(TransactionTransitions::notFound);
	}

	/**
	 * Locks the transaction for a command of {@code userId}: a stranger gets 404, a stale
	 * version 409 {@code VERSION_CONFLICT}.
	 */
	public Transaction lockForParty(UUID transactionId, UUID userId, @Nullable Long expectedVersion) {
		Transaction transaction = lock(transactionId);
		transaction.roleOf(userId);
		if (expectedVersion != null) {
			transaction.requireVersion(expectedVersion);
		}
		return transaction;
	}

	/**
	 * Stores a new transaction and its first history row. The insert is flushed at once,
	 * so a partial unique index violation surfaces here as
	 * {@code DataIntegrityViolationException}.
	 */
	public Transaction recordNew(Transaction.Created created, @Nullable UUID idempotencyKey) {
		Transaction saved = transactions.saveAndFlush(created.transaction());
		history.append(saved.getId(), created.history(), idempotencyKey, saved.getUpdatedAt());
		return saved;
	}

	/**
	 * Stores a change made by one of the {@link Transaction} transitions and its history
	 * row. Flushed at once for the same reason as {@link #recordNew}.
	 */
	public void record(Transaction transaction, HistoryEntry entry, @Nullable UUID idempotencyKey) {
		transactions.saveAndFlush(transaction);
		history.append(transaction.getId(), entry, idempotencyKey, transaction.getUpdatedAt());
	}

	static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.TRANSACTION_NOT_FOUND, "Transaction not found.");
	}

}

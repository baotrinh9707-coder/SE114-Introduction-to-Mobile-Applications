package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * One row of {@code transaction_status_history} produced by a transition (FR-TX-13). The
 * application adds the transaction id, the request's Idempotency-Key and the time when it
 * stores the row in the same commit as the state change.
 */
public record HistoryEntry(@Nullable TransactionStatus from, TransactionStatus to, TransactionAction action,
		@Nullable Long price, Actor actor, @Nullable String reason) {

	public static final int MAX_REASON_LENGTH = 200;

	public HistoryEntry {
		Objects.requireNonNull(to, "to");
		Objects.requireNonNull(action, "action");
		Objects.requireNonNull(actor, "actor");
		if (reason != null && reason.length() > MAX_REASON_LENGTH) {
			reason = reason.substring(0, MAX_REASON_LENGTH);
		}
	}

}

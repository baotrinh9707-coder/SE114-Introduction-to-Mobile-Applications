package vn.edu.uit.nearby.nearby_backend.payment.domain.ledger;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * One balanced journal: Σ debit = Σ credit (FR-PM-06, NFR-27). The database checks the
 * same rule again at commit.
 *
 * @param refundId set on REFUND_REQUEST and REFUND_SETTLE
 * @param payoutId set on PAYOUT
 */
public record LedgerJournal(UUID journalId, JournalType type, UUID paymentId, UUID transactionId,
		@Nullable UUID refundId, @Nullable UUID payoutId, List<LedgerLine> lines) {

	public LedgerJournal {
		Objects.requireNonNull(journalId, "journalId");
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(paymentId, "paymentId");
		Objects.requireNonNull(transactionId, "transactionId");
		lines = List.copyOf(lines);
		if (lines.size() < 2) {
			throw new IllegalArgumentException("A journal has at least two lines");
		}
		if (lines.stream().mapToLong(LedgerLine::signedAmount).sum() != 0) {
			throw new IllegalArgumentException("Unbalanced " + type + " journal");
		}
	}

	public long totalDebit() {
		return lines.stream().mapToLong(LedgerLine::debit).sum();
	}

}

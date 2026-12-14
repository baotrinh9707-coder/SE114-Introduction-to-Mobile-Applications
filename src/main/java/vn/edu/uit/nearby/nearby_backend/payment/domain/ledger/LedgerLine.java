package vn.edu.uit.nearby.nearby_backend.payment.domain.ledger;

import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * One line of a journal: a debit or a credit in VND, never both (BR-12).
 *
 * @param ownerUserId the seller on SELLER_PAYABLE, the buyer on REFUND_PAYABLE
 * @param reversesEntryId the line a REVERSAL corrects
 */
public record LedgerLine(LedgerAccount account, @Nullable UUID ownerUserId, long debit, long credit,
		@Nullable Long reversesEntryId) {

	public LedgerLine {
		Objects.requireNonNull(account, "account");
		if (debit < 0 || credit < 0 || (debit == 0) == (credit == 0)) {
			throw new IllegalArgumentException("A ledger line is a positive debit or a positive credit");
		}
	}

	public static LedgerLine debit(LedgerAccount account, @Nullable UUID owner, long amount) {
		return new LedgerLine(account, owner, amount, 0, null);
	}

	public static LedgerLine credit(LedgerAccount account, @Nullable UUID owner, long amount) {
		return new LedgerLine(account, owner, 0, amount, null);
	}

	/**
	 * @return debit minus credit
	 */
	public long signedAmount() {
		return debit - credit;
	}

	LedgerLine reversed(long entryId) {
		return new LedgerLine(account, ownerUserId, credit, debit, entryId);
	}

}

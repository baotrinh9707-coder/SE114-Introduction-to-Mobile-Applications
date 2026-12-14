package vn.edu.uit.nearby.nearby_backend.payment.domain.ledger;

import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.ESCROW_LIABILITY;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.GATEWAY_CLEARING;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.PLATFORM_FEE_REVENUE;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.REFUND_PAYABLE;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.SELLER_PAYABLE;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * The journals of SRS appendix D ({@code tab:ledger}), one builder per business event.
 * With price 500 000 and fee 10 000: CAPTURE 510 000, RELEASE 510 000 → 500 000 + 10 000,
 * PAYOUT 500 000, REFUND_REQUEST and REFUND_SETTLE 510 000. VietQR and CASH write nothing
 * (BR-10).
 */
public final class Journals {

	private Journals() {
	}

	/**
	 * SUCCEEDED_HELD: the gateway holds the buyer's money for us.
	 */
	public static LedgerJournal capture(Subject p) {
		return journal(JournalType.CAPTURE, p, null, null, LedgerLine.debit(GATEWAY_CLEARING, null, p.total()),
				LedgerLine.credit(ESCROW_LIABILITY, null, p.total()));
	}

	/**
	 * RELEASED: the price becomes the seller's, the fee the platform's (FR-PM-07).
	 */
	public static LedgerJournal release(Subject p) {
		List<LedgerLine> lines = new ArrayList<>();
		lines.add(LedgerLine.debit(ESCROW_LIABILITY, null, p.total()));
		lines.add(LedgerLine.credit(SELLER_PAYABLE, p.sellerId(), p.amount()));
		if (p.fee() > 0) {
			lines.add(LedgerLine.credit(PLATFORM_FEE_REVENUE, null, p.fee()));
		}
		return new LedgerJournal(UUID.randomUUID(), JournalType.RELEASE, p.paymentId(), p.transactionId(), null, null,
				lines);
	}

	/**
	 * PAID: the seller's money left through the payout.
	 */
	public static LedgerJournal payout(Subject p, UUID payoutId) {
		return journal(JournalType.PAYOUT, p, null, payoutId,
				LedgerLine.debit(SELLER_PAYABLE, p.sellerId(), p.amount()),
				LedgerLine.credit(GATEWAY_CLEARING, null, p.amount()));
	}

	/**
	 * REFUND_PENDING: the held money is owed back to the buyer (FR-PM-08).
	 */
	public static LedgerJournal refundRequest(Subject p, UUID refundId) {
		return journal(JournalType.REFUND_REQUEST, p, refundId, null,
				LedgerLine.debit(ESCROW_LIABILITY, null, p.total()),
				LedgerLine.credit(REFUND_PAYABLE, p.buyerId(), p.total()));
	}

	/**
	 * REFUNDED: the provider returned the money.
	 */
	public static LedgerJournal refundSettle(Subject p, UUID refundId) {
		return journal(JournalType.REFUND_SETTLE, p, refundId, null,
				LedgerLine.debit(REFUND_PAYABLE, p.buyerId(), p.total()),
				LedgerLine.credit(GATEWAY_CLEARING, null, p.total()));
	}

	/**
	 * A correction (BR-12): the opposite of each stored line, pointing at it.
	 * @param storedLines the lines to correct by their {@code ledger_entries.id}
	 */
	public static LedgerJournal reversal(LedgerJournal original, Map<Long, LedgerLine> storedLines) {
		Objects.requireNonNull(original, "original");
		List<LedgerLine> lines = storedLines.entrySet()
			.stream()
			.sorted(Map.Entry.comparingByKey())
			.map(entry -> entry.getValue().reversed(entry.getKey()))
			.toList();
		return new LedgerJournal(UUID.randomUUID(), JournalType.REVERSAL, original.paymentId(),
				original.transactionId(), original.refundId(), original.payoutId(), lines);
	}

	private static LedgerJournal journal(JournalType type, Subject p, @Nullable UUID refundId, @Nullable UUID payoutId,
			LedgerLine debit, LedgerLine credit) {
		return new LedgerJournal(UUID.randomUUID(), type, p.paymentId(), p.transactionId(), refundId, payoutId,
				List.of(debit, credit));
	}

	/**
	 * The payment a journal is about.
	 *
	 * @param amount the price, owed to the seller
	 * @param fee the buyer's Safe Payment fee, the platform's revenue
	 */
	public record Subject(UUID paymentId, UUID transactionId, UUID buyerId, UUID sellerId, long amount, long fee) {

		public long total() {
			return amount + fee;
		}

	}

}

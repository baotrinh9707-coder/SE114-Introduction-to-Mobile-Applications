package vn.edu.uit.nearby.nearby_backend.payment.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.JournalType;
import vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerJournal;
import vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerLine;

/**
 * Appends journals to {@code ledger_entries} (FR-PM-06). Lines are never updated or
 * deleted; the database refuses both and checks each journal's balance at commit.
 */
@Repository
public class LedgerRepository {

	private final JdbcClient jdbc;

	LedgerRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void append(LedgerJournal journal, String memo, Instant now) {
		for (LedgerLine line : journal.lines()) {
			jdbc.sql("""
					INSERT INTO ledger_entries (journal_id, journal_type, account_code, owner_user_id, payment_id,
					                            refund_id, payout_id, transaction_id, debit, credit, reverses_entry_id,
					                            memo, created_at)
					VALUES (:journal, :type, :account, :owner, :payment, :refund, :payout, :tx, :debit, :credit,
					        :reverses, :memo, :at)""")
				.param("journal", journal.journalId())
				.param("type", journal.type().name())
				.param("account", line.account().name())
				.param("owner", line.ownerUserId())
				.param("payment", journal.paymentId())
				.param("refund", journal.refundId())
				.param("payout", journal.payoutId())
				.param("tx", journal.transactionId())
				.param("debit", line.debit())
				.param("credit", line.credit())
				.param("reverses", line.reversesEntryId())
				.param("memo", memo)
				.param("at", Timestamp.from(now))
				.update();
		}
	}

	public long countJournals(UUID paymentId, JournalType type) {
		return jdbc.sql("""
				SELECT count(DISTINCT journal_id) FROM ledger_entries
				WHERE payment_id = :payment AND journal_type = :type""")
			.param("payment", paymentId)
			.param("type", type.name())
			.query(Long.class)
			.single();
	}

}

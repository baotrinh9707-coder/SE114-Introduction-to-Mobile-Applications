package vn.edu.uit.nearby.nearby_backend.payment.domain.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.ESCROW_LIABILITY;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.GATEWAY_CLEARING;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.PLATFORM_FEE_REVENUE;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.REFUND_PAYABLE;
import static vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.LedgerAccount.SELLER_PAYABLE;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.payment.domain.ledger.Journals.Subject;

@DisplayName("Journals: SRS appendix D tab:ledger with P = 500 000, F = 10 000")
class JournalsTests {

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private final Subject payment = new Subject(UUID.randomUUID(), UUID.randomUUID(), buyer, seller, 500_000, 10_000);

	@Test
	@DisplayName("SUCCEEDED_HELD: GATEWAY_CLEARING 510 000 / ESCROW_LIABILITY 510 000")
	void capture() {
		LedgerJournal journal = Journals.capture(payment);

		assertThat(journal.type()).isEqualTo(JournalType.CAPTURE);
		assertThat(journal.lines()).containsExactly(LedgerLine.debit(GATEWAY_CLEARING, null, 510_000),
				LedgerLine.credit(ESCROW_LIABILITY, null, 510_000));
	}

	@Test
	@DisplayName("RELEASED: ESCROW_LIABILITY 510 000 / SELLER_PAYABLE 500 000 (seller); PLATFORM_FEE_REVENUE 10 000")
	void release() {
		assertThat(Journals.release(payment).lines()).containsExactly(LedgerLine.debit(ESCROW_LIABILITY, null, 510_000),
				LedgerLine.credit(SELLER_PAYABLE, seller, 500_000),
				LedgerLine.credit(PLATFORM_FEE_REVENUE, null, 10_000));
	}

	@Test
	@DisplayName("a release without a fee has no fee line")
	void releaseWithoutFee() {
		Subject noFee = new Subject(UUID.randomUUID(), UUID.randomUUID(), buyer, seller, 500_000, 0);

		assertThat(Journals.release(noFee).lines()).hasSize(2);
	}

	@Test
	@DisplayName("PAID: SELLER_PAYABLE 500 000 (seller) / GATEWAY_CLEARING 500 000, with the payout id")
	void payout() {
		UUID payoutId = UUID.randomUUID();

		LedgerJournal journal = Journals.payout(payment, payoutId);

		assertThat(journal.payoutId()).isEqualTo(payoutId);
		assertThat(journal.lines()).containsExactly(LedgerLine.debit(SELLER_PAYABLE, seller, 500_000),
				LedgerLine.credit(GATEWAY_CLEARING, null, 500_000));
	}

	@Test
	@DisplayName("REFUND_PENDING: ESCROW_LIABILITY 510 000 / REFUND_PAYABLE 510 000 (buyer)")
	void refundRequest() {
		UUID refundId = UUID.randomUUID();

		LedgerJournal journal = Journals.refundRequest(payment, refundId);

		assertThat(journal.refundId()).isEqualTo(refundId);
		assertThat(journal.lines()).containsExactly(LedgerLine.debit(ESCROW_LIABILITY, null, 510_000),
				LedgerLine.credit(REFUND_PAYABLE, buyer, 510_000));
	}

	@Test
	@DisplayName("REFUNDED: REFUND_PAYABLE 510 000 (buyer) / GATEWAY_CLEARING 510 000")
	void refundSettle() {
		assertThat(Journals.refundSettle(payment, UUID.randomUUID()).lines()).containsExactly(
				LedgerLine.debit(REFUND_PAYABLE, buyer, 510_000), LedgerLine.credit(GATEWAY_CLEARING, null, 510_000));
	}

	@Test
	@DisplayName("a REVERSAL is the opposite of each corrected line and points at it (BR-12)")
	void reversal() {
		LedgerJournal capture = Journals.capture(payment);

		LedgerJournal reversal = Journals.reversal(capture,
				Map.of(11L, capture.lines().get(0), 12L, capture.lines().get(1)));

		assertThat(reversal.type()).isEqualTo(JournalType.REVERSAL);
		assertThat(reversal.journalId()).isNotEqualTo(capture.journalId());
		assertThat(reversal.lines()).containsExactly(new LedgerLine(GATEWAY_CLEARING, null, 0, 510_000, 11L),
				new LedgerLine(ESCROW_LIABILITY, null, 510_000, 0, 12L));
	}

	@Test
	@DisplayName("an unbalanced or one-line journal is refused before it reaches the database")
	void unbalancedRefused() {
		assertThatThrownBy(() -> new LedgerJournal(UUID.randomUUID(), JournalType.CAPTURE, UUID.randomUUID(),
				UUID.randomUUID(), null, null,
				List.of(LedgerLine.debit(GATEWAY_CLEARING, null, 510_000),
						LedgerLine.credit(ESCROW_LIABILITY, null, 500_000))))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new LedgerJournal(UUID.randomUUID(), JournalType.CAPTURE, UUID.randomUUID(),
				UUID.randomUUID(), null, null, List.of(LedgerLine.debit(GATEWAY_CLEARING, null, 1))))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("a line is a positive debit or a positive credit")
	void lineShape() {
		assertThatThrownBy(() -> new LedgerLine(GATEWAY_CLEARING, null, 1, 1, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new LedgerLine(GATEWAY_CLEARING, null, 0, 0, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new LedgerLine(GATEWAY_CLEARING, null, -1, 0, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(Journals.capture(payment).totalDebit()).isEqualTo(510_000);
	}

}

package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.NOW;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;

@DisplayName("Transaction.choosePaymentMethod (FR-PM-01, for Payment)")
class TransactionPaymentMethodTests {

	@Test
	@DisplayName("the buyer of an ACCEPTED transaction chooses; a SET_PAYMENT_METHOD row is recorded")
	void buyerChooses() {
		Transaction transaction = TransactionFixtures.accepted();

		HistoryEntry entry = transaction.choosePaymentMethod(transaction.getBuyerId(), PaymentMethod.SAFE_PAYMENT, NOW);

		assertThat(transaction.getPaymentMethod()).isEqualTo(PaymentMethod.SAFE_PAYMENT);
		assertThat(entry.action()).isEqualTo(TransactionAction.SET_PAYMENT_METHOD);
		assertThat(entry.reason()).isEqualTo("SAFE_PAYMENT");
	}

	@Test
	@DisplayName("the seller may not choose (403); an OFFERED transaction cannot be paid (409)")
	void guards() {
		Transaction accepted = TransactionFixtures.accepted();
		Transaction offered = TransactionFixtures.offered();

		assertThatThrownBy(() -> accepted.choosePaymentMethod(accepted.getSellerId(), PaymentMethod.CASH, NOW))
			.isInstanceOf(OperationNotAllowedException.class);
		assertThatThrownBy(() -> offered.choosePaymentMethod(offered.getBuyerId(), PaymentMethod.CASH, NOW))
			.isInstanceOf(ConflictException.class);
	}

}

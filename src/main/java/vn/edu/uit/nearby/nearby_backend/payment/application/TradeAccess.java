package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * The transaction a payment command is about, read through Transaction's facade (plan
 * PD-1), with the guards every payment command shares: a stranger gets 404 (FR-ID-18),
 * the seller 403 for a buyer's command, and only an ACCEPTED transaction can be paid.
 */
@Component
class TradeAccess {

	private final TransactionLookup transactions;

	TradeAccess(TransactionLookup transactions) {
		this.transactions = transactions;
	}

	TransactionSnapshot forParty(UUID transactionId, UUID userId) {
		TransactionSnapshot transaction = transactions.find(transactionId).orElseThrow(TradeAccess::notFound);
		if (!transaction.isParty(userId)) {
			throw notFound();
		}
		return transaction;
	}

	/**
	 * FR-PM-01, FR-PM-03, FR-PM-04: the buyer pays an ACCEPTED transaction.
	 */
	TransactionSnapshot forPayingBuyer(UUID transactionId, UUID userId) {
		TransactionSnapshot transaction = forParty(transactionId, userId);
		if (!transaction.buyerId().equals(userId)) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED, "Only the buyer chooses how to pay.");
		}
		if (!TransactionSnapshot.ACCEPTED.equals(transaction.status())) {
			throw new ConflictException(ErrorCodes.TRANSACTION_NOT_ACCEPTED, "The transaction is not in progress.",
					Map.of("status", transaction.status()));
		}
		return transaction;
	}

	static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.TRANSACTION_NOT_FOUND, "Transaction not found.");
	}

}

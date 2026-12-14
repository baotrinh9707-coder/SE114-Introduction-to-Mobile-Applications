package vn.edu.uit.nearby.nearby_backend.payment.application;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AccountDeletionBlocker;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentLookup;
import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.RefundRequests;
import vn.edu.uit.nearby.nearby_backend.payment.domain.Payment;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PaymentStatus;
import vn.edu.uit.nearby.nearby_backend.payment.domain.PayoutStatus;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PaymentRepository;
import vn.edu.uit.nearby.nearby_backend.payment.infrastructure.PayoutRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * The payment module's answers to other modules: the account deletion SPI of Identity
 * (register ID-W3, payment part), the refund facade for Moderation (PM-W1) and the
 * payment lookup. Every method joins the caller's database transaction.
 */
@Service
@Transactional
public class PaymentModuleApi implements AccountDeletionBlocker, RefundRequests, PaymentLookup {

	/**
	 * {@code ACCOUNT_DELETION_BLOCKED} blocker codes (FR-ID-16).
	 */
	static final String PAYMENT_HELD = "PAYMENT_HELD";

	static final String PAYOUT_PENDING = "PAYOUT_PENDING";

	private final PaymentRepository payments;

	private final PayoutRepository payouts;

	private final RefundService refunds;

	PaymentModuleApi(PaymentRepository payments, PayoutRepository payouts, RefundService refunds) {
		this.payments = payments;
		this.payouts = payouts;
		this.refunds = refunds;
	}

	/**
	 * ID-W3: held money (SUCCEEDED_HELD, or a refund not finished) as buyer or seller,
	 * and a payout not yet paid to the seller, block the deletion.
	 */
	@Override
	@Transactional(readOnly = true)
	public List<String> pendingObligations(UUID userId) {
		List<String> obligations = new ArrayList<>();
		if (payments.countByPartyInStatus(userId, EnumSet.of(PaymentStatus.SUCCEEDED_HELD, PaymentStatus.REFUND_PENDING,
				PaymentStatus.REFUND_FAILED)) > 0) {
			obligations.add(PAYMENT_HELD);
		}
		if (payouts.countBySellerInStatus(userId,
				EnumSet.of(PayoutStatus.PENDING, PayoutStatus.PROCESSING, PayoutStatus.FAILED)) > 0) {
			obligations.add(PAYOUT_PENDING);
		}
		return obligations;
	}

	/**
	 * PM-W1 (FR-MD-07).
	 */
	@Override
	public RefundOutcome request(UUID transactionId, RefundReason reason, @Nullable UUID requestedBy) {
		if (refunds.wasReleased(transactionId)) {
			throw new ConflictException(ErrorCodes.PAYMENT_ALREADY_RELEASED,
					"The money was already released to the seller.");
		}
		return refunds.closeForTransaction(transactionId, reason, requestedBy);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PaymentSummary> latestForTransaction(UUID transactionId) {
		return payments.findFirstByTransactionIdOrderByCreatedAtDesc(transactionId).map(PaymentModuleApi::summaryOf);
	}

	private static PaymentSummary summaryOf(Payment p) {
		return new PaymentSummary(p.getId(), p.getTransactionId(), p.getMethod().name(), p.getStatus().name(),
				p.getProvider(), p.getAmount(), p.getFee(), p.totalAmount(), p.getCreatedAt());
	}

}

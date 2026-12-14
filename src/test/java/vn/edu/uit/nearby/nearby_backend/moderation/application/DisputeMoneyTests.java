package vn.edu.uit.nearby.nearby_backend.moderation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.moderation.TradeTranscripts;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.Decision;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.Dispute;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeResolution;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeWindow;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.NewDispute;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.NewDispute.Subject;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.DisputeEvidenceStore;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.DisputeRepository;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentLookup;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentLookup.PaymentSummary;
import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.RefundRequests;
import vn.edu.uit.nearby.nearby_backend.reputation.ModerationPenalties;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewModeration;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionHold;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * PM-W1 / plan R13 money branches of UC-AD-06 that need a payment in a given state: a
 * REFUND after the transaction ended goes to Payment's refund facade, and money already
 * released refuses REFUND at proposal and at approval (E3).
 */
class DisputeMoneyTests {

	private static final Instant NOW = Instant.parse("2026-12-06T08:00:00Z");

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private final UUID transactionId = UUID.randomUUID();

	private final UUID moderator = UUID.randomUUID();

	private final UUID finance = UUID.randomUUID();

	private final DisputeRepository disputes = mock(DisputeRepository.class);

	private final DisputeEvidenceStore evidence = mock(DisputeEvidenceStore.class);

	private final TransactionLookup transactions = mock(TransactionLookup.class);

	private final TransactionHold holds = mock(TransactionHold.class);

	private final PaymentLookup payments = mock(PaymentLookup.class);

	private final RefundRequests refunds = mock(RefundRequests.class);

	private final ModerationPenalties penalties = mock(ModerationPenalties.class);

	private DisputeService service;

	private Dispute dispute;

	@BeforeEach
	void setUp() {
		service = new DisputeService(disputes, evidence, mock(EvidenceImageService.class), transactions, holds,
				payments, refunds, mock(ReviewModeration.class), penalties, mock(SanctionService.class),
				mock(TradeTranscripts.class), mock(UserSummaries.class), mock(ModerationParameters.class),
				mock(AdminAudit.class), mock(ApplicationEventPublisher.class), Clock.fixed(NOW, ZoneOffset.UTC));
		dispute = Dispute.open(new NewDispute(DisputeType.PAYMENT,
				Subject.transaction(transactionId, UUID.randomUUID()), buyer, seller, "NOT_AS_DESCRIBED", "Hàng lỗi"),
				DisputeWindow.whileTransactionOpen(), NOW);
		dispute.claim(moderator, NOW);
		when(disputes.findLockedById(dispute.getId())).thenReturn(Optional.of(dispute));
		when(disputes.saveAndFlush(any(Dispute.class))).thenAnswer(call -> call.getArgument(0));
		when(evidence.ofDispute(any())).thenReturn(List.of());
		when(transactions.find(transactionId)).thenReturn(Optional.of(snapshot("COMPLETED")));
	}

	private TransactionSnapshot snapshot(String status) {
		return new TransactionSnapshot(transactionId, UUID.randomUUID(), buyer, seller, status, 500_000, 500_000,
				"SAFE_PAYMENT", "SUCCEEDED_HELD", false, 3, NOW, false, null);
	}

	private void paymentIs(String status) {
		when(payments.latestForTransaction(transactionId)).thenReturn(Optional.of(new PaymentSummary(UUID.randomUUID(),
				transactionId, "SAFE_PAYMENT", status, "SANDBOX", 500_000, 10_000, 510_000, NOW)));
	}

	@Test
	@DisplayName("R13: REFUND after completion asks Payment for a DISPUTE_UPHELD refund once Finance approves")
	void refundsThroughPayment() {
		paymentIs("SUCCEEDED_HELD");
		dispute.resolve(new DisputeResolution(moderator, DisputeOutcome.UPHELD, Set.of(DisputeAction.REFUND), "Đúng"),
				NOW);

		service.approve(finance, dispute.getId(), dispute.getVersion());

		verify(refunds).request(transactionId, RefundReason.DISPUTE_UPHELD, moderator);
		verify(holds, never()).settle(any(), any(), any(), anyString());
		verify(penalties).unfreeze(dispute.getId(), transactionId);
	}

	@Test
	@DisplayName("E3: REFUND for money already released is 409 PAYMENT_ALREADY_RELEASED at proposal")
	void refusesReleasedMoneyAtProposal() {
		paymentIs("RELEASED");

		BusinessException error = catchThrowableOfType(BusinessException.class,
				() -> service.decide(dispute.getId(), new Decision(moderator, dispute.getVersion(),
						DisputeOutcome.UPHELD, Set.of(DisputeAction.REFUND), "Hoàn tiền")));

		assertThat(error.getCode()).isEqualTo(ErrorCodes.PAYMENT_ALREADY_RELEASED);
	}

	@Test
	@DisplayName("E3: released between proposal and approval is 409 PAYMENT_ALREADY_RELEASED, nothing refunded")
	void refusesReleasedMoneyAtApproval() {
		dispute.resolve(new DisputeResolution(moderator, DisputeOutcome.UPHELD, Set.of(DisputeAction.REFUND), "Đúng"),
				NOW);
		paymentIs("RELEASED");

		BusinessException error = catchThrowableOfType(BusinessException.class,
				() -> service.approve(finance, dispute.getId(), dispute.getVersion()));

		assertThat(error.getCode()).isEqualTo(ErrorCodes.PAYMENT_ALREADY_RELEASED);
		verify(refunds, never()).request(any(), eq(RefundReason.DISPUTE_UPHELD), any());
	}

}

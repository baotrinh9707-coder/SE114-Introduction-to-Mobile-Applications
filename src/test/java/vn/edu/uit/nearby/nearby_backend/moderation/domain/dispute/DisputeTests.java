package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.MODERATOR;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.APPLY_PENALTY;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.REFUND;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.RESTORE_SCORE;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.NewDispute.Subject;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("Dispute: FR-MD-07, UC-SP-02/03, UC-AD-06 (two-person rule, plan D7)")
class DisputeTests {

	private static final UUID BUYER = UUID.fromString("00000000-0000-0000-0000-0000000000f1");

	private static final UUID SELLER = UUID.fromString("00000000-0000-0000-0000-0000000000f2");

	private static final UUID FINANCE = UUID.fromString("00000000-0000-0000-0000-0000000000f3");

	private static final UUID TRANSACTION = UUID.fromString("00000000-0000-0000-0000-0000000000f4");

	private static final DisputeWindow OPEN_WINDOW = DisputeWindow.whileTransactionOpen();

	@Nested
	@DisplayName("open and withdraw (UC-SP-02/03)")
	class OpenAndWithdraw {

		@Test
		@DisplayName("a new dispute is OPEN with its subject and parties")
		void opens() {
			Dispute dispute = transactionDispute();

			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.OPEN);
			assertThat(dispute.getType()).isEqualTo(DisputeType.TRANSACTION);
			assertThat(dispute.getTransactionId()).isEqualTo(TRANSACTION);
			assertThat(dispute.getRaisedBy()).isEqualTo(BUYER);
			assertThat(dispute.getAgainstUserId()).isEqualTo(SELLER);
			assertThat(dispute.getReasonCode()).isEqualTo("ITEM_NOT_AS_DESCRIBED");
			assertThat(dispute.getDescription()).isEqualTo("Screen is broken");
			assertThat(dispute.isParty(BUYER)).isTrue();
			assertThat(dispute.isParty(MODERATOR)).isFalse();
			assertThat(dispute.proposal()).isEmpty();
			assertThat(dispute.resolutionActions().actions()).isEmpty();
		}

		@Test
		@DisplayName("outside the window it is 409 DISPUTE_WINDOW_CLOSED (7 d + 1 s after completion)")
		void windowClosed() {
			DisputeWindow window = DisputeWindow.after(NOW, Duration.ofDays(7));

			assertThatThrownBy(
					() -> Dispute.open(request(DisputeType.TRANSACTION, Subject.transaction(TRANSACTION, null)), window,
							NOW.plus(Duration.ofDays(7)).plusSeconds(1)))
				.isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "DISPUTE_WINDOW_CLOSED");
		}

		@Test
		@DisplayName("REVIEW needs the review, NO_SHOW the appointment; reason code and description are required")
		void requiredFields() {
			assertThatThrownBy(() -> Dispute.open(request(DisputeType.REVIEW, Subject.transaction(TRANSACTION, null)),
					OPEN_WINDOW, NOW))
				.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> Dispute.open(request(DisputeType.NO_SHOW, Subject.transaction(TRANSACTION, null)),
					OPEN_WINDOW, NOW))
				.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> Dispute.open(new NewDispute(DisputeType.TRANSACTION,
					Subject.transaction(TRANSACTION, null), BUYER, SELLER, "X", " "), OPEN_WINDOW, NOW))
				.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> Dispute.open(new NewDispute(DisputeType.TRANSACTION,
					Subject.transaction(TRANSACTION, null), BUYER, SELLER, "X".repeat(31), "d"), OPEN_WINDOW, NOW))
				.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> Dispute.open(new NewDispute(DisputeType.TRANSACTION,
					Subject.transaction(TRANSACTION, null), BUYER, SELLER, "X", "d".repeat(1001)), OPEN_WINDOW, NOW))
				.isInstanceOf(InvalidRequestException.class);
		}

		@Test
		@DisplayName("a REVIEW and a NO_SHOW dispute keep their review and appointment")
		void typeReferences() {
			UUID review = UUID.randomUUID();
			UUID appointment = UUID.randomUUID();

			Dispute reviewDispute = Dispute
				.open(request(DisputeType.REVIEW, new Subject(TRANSACTION, review, null, null)), OPEN_WINDOW, NOW);
			Dispute noShow = Dispute.open(
					request(DisputeType.NO_SHOW, new Subject(TRANSACTION, null, appointment, null)), OPEN_WINDOW, NOW);

			assertThat(reviewDispute.getReviewId()).isEqualTo(review);
			assertThat(noShow.getAppointmentId()).isEqualTo(appointment);
		}

		@Test
		@DisplayName("the two parties must differ")
		void twoParties() {
			assertThatThrownBy(() -> Dispute.open(new NewDispute(DisputeType.TRANSACTION,
					Subject.transaction(TRANSACTION, null), BUYER, BUYER, "X", "d"), OPEN_WINDOW, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		@DisplayName("the opener withdraws an OPEN dispute; the other party gets 403")
		void withdraw() {
			Dispute dispute = transactionDispute();

			assertThatThrownBy(() -> dispute.withdraw(SELLER, NOW)).isInstanceOf(OperationNotAllowedException.class)
				.hasFieldOrPropertyWithValue("code", "ACCESS_DENIED");
			dispute.withdraw(BUYER, NOW.plusSeconds(3));

			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.WITHDRAWN);
			assertThat(dispute.getWithdrawnAt()).isEqualTo(NOW.plusSeconds(3));
		}

		@Test
		@DisplayName("withdraw only while OPEN: IN_REVIEW is 409 DISPUTE_STATUS_CONFLICT")
		void withdrawOnlyOpen() {
			Dispute dispute = claimedDispute();

			assertThatThrownBy(() -> dispute.withdraw(BUYER, NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "DISPUTE_STATUS_CONFLICT");
		}

	}

	@Nested
	@DisplayName("resolve (UC-AD-06)")
	class Resolve {

		@Test
		@DisplayName("a party cannot claim: 403 SAME_OPERATOR_FORBIDDEN (E2)")
		void partyCannotClaim() {
			Dispute dispute = transactionDispute();

			assertThatThrownBy(() -> dispute.claim(SELLER, NOW)).isInstanceOf(OperationNotAllowedException.class)
				.hasFieldOrPropertyWithValue("code", "SAME_OPERATOR_FORBIDDEN");
		}

		@Test
		@DisplayName("without a money action the decision resolves at once (step 5)")
		void resolvesWithoutMoney() {
			Dispute dispute = claimedDispute();

			ResolutionStep step = dispute.resolve(
					new DisputeResolution(MODERATOR, DisputeOutcome.UPHELD, Set.of(APPLY_PENALTY), "Seller lied"),
					NOW.plusSeconds(60));

			assertThat(step).isEqualTo(ResolutionStep.RESOLVED);
			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.RESOLVED_UPHELD);
			assertThat(dispute.resolutionActions().actions()).containsExactly(APPLY_PENALTY);
			assertThat(dispute.getResolutionNote()).isEqualTo("Seller lied");
			assertThat(dispute.getResolvedBy()).isEqualTo(MODERATOR);
			assertThat(dispute.getResolvedAt()).isEqualTo(NOW.plusSeconds(60));
		}

		@Test
		@DisplayName("a money action stays IN_REVIEW with the proposal (step 6)")
		void moneyActionIsProposed() {
			Dispute dispute = claimedDispute();

			ResolutionStep step = dispute.resolve(refundDecision(), NOW);

			assertThat(step).isEqualTo(ResolutionStep.AWAITING_APPROVAL);
			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.IN_REVIEW);
			assertThat(dispute.proposal()).hasValueSatisfying(proposal -> {
				assertThat(proposal.outcome()).isEqualTo(DisputeOutcome.UPHELD);
				assertThat(proposal.actions().actions()).containsExactly(REFUND);
				assertThat(proposal.proposedBy()).isEqualTo(MODERATOR);
				assertThat(proposal.note()).isEqualTo("Item not received");
			});
			assertThatThrownBy(() -> dispute.resolve(refundDecision(), NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "DISPUTE_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("the proposer or a party approving is 403 SAME_OPERATOR_FORBIDDEN (E2)")
		void approverIsAnotherPerson() {
			Dispute dispute = claimedDispute();
			dispute.resolve(refundDecision(), NOW);

			for (UUID sameOperator : new UUID[] { MODERATOR, BUYER, SELLER }) {
				assertThatThrownBy(() -> dispute.approveProposal(sameOperator, NOW))
					.isInstanceOf(OperationNotAllowedException.class)
					.hasFieldOrPropertyWithValue("code", "SAME_OPERATOR_FORBIDDEN");
			}
			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.IN_REVIEW);
		}

		@Test
		@DisplayName("Finance approval resolves with the proposal; the proposer stays the decider (step 7)")
		void approvalResolves() {
			Dispute dispute = claimedDispute();
			dispute.resolve(refundDecision(), NOW);

			dispute.approveProposal(FINANCE, NOW.plusSeconds(30));

			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.RESOLVED_UPHELD);
			assertThat(dispute.resolutionActions().actions()).containsExactly(REFUND);
			assertThat(dispute.getResolvedBy()).isEqualTo(MODERATOR);
			assertThat(dispute.getApprovedBy()).isEqualTo(FINANCE);
			assertThat(dispute.getApprovedAt()).isEqualTo(NOW.plusSeconds(30));
		}

		@Test
		@DisplayName("a rejected proposal returns to IN_REVIEW without a proposal; the moderator decides again (A4)")
		void rejectionReturnsToReview() {
			Dispute dispute = claimedDispute();
			dispute.resolve(refundDecision(), NOW);

			assertThatThrownBy(() -> dispute.rejectProposal(FINANCE, null, NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
			dispute.rejectProposal(FINANCE, "Amount does not match", NOW);

			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.IN_REVIEW);
			assertThat(dispute.proposal()).isEmpty();
			assertThat(dispute.resolve(new DisputeResolution(MODERATOR, DisputeOutcome.REJECTED, Set.of(), "No proof"),
					NOW))
				.isEqualTo(ResolutionStep.RESOLVED);
			assertThat(dispute.getStatus()).isEqualTo(DisputeStatus.RESOLVED_REJECTED);
		}

		@Test
		@DisplayName("approve or reject without a pending proposal is 409 DISPUTE_STATUS_CONFLICT")
		void nothingToApprove() {
			Dispute dispute = claimedDispute();

			assertThatThrownBy(() -> dispute.approveProposal(FINANCE, NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "DISPUTE_STATUS_CONFLICT");
			assertThatThrownBy(() -> dispute.rejectProposal(FINANCE, "r", NOW)).isInstanceOf(ConflictException.class);
		}

		@Test
		@DisplayName("resolve needs IN_REVIEW, a reason, fitting actions and a non-party moderator")
		void resolveGuards() {
			Dispute open = transactionDispute();
			Dispute claimed = claimedDispute();

			assertThatThrownBy(() -> open.resolve(refundDecision(), NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "DISPUTE_STATUS_CONFLICT");
			assertThatThrownBy(() -> claimed
				.resolve(new DisputeResolution(MODERATOR, DisputeOutcome.UPHELD, Set.of(RESTORE_SCORE), ""), NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
			assertThatThrownBy(() -> claimed.resolve(
					new DisputeResolution(MODERATOR, DisputeOutcome.UPHELD, Set.of(DisputeAction.HIDE_REVIEW), "r"),
					NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "INVALID_DISPUTE_ACTION");
			assertThatThrownBy(
					() -> claimed.resolve(new DisputeResolution(BUYER, DisputeOutcome.UPHELD, Set.of(), "r"), NOW))
				.isInstanceOf(OperationNotAllowedException.class);
		}

		@Test
		@DisplayName("the reputation reversal is marked once (FR-RP-11); a stale version is 409 VERSION_CONFLICT")
		void reversalAndVersion() {
			Dispute dispute = transactionDispute();

			assertThat(dispute.markReputationReversed(NOW)).isTrue();
			assertThat(dispute.markReputationReversed(NOW)).isFalse();
			dispute.requireVersion(0);
			assertThatThrownBy(() -> dispute.requireVersion(1)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "VERSION_CONFLICT");
		}

	}

	private static DisputeResolution refundDecision() {
		return new DisputeResolution(MODERATOR, DisputeOutcome.UPHELD, Set.of(REFUND), "Item not received");
	}

	private static Dispute transactionDispute() {
		return Dispute.open(request(DisputeType.TRANSACTION, Subject.transaction(TRANSACTION, UUID.randomUUID())),
				OPEN_WINDOW, NOW);
	}

	private static Dispute claimedDispute() {
		Dispute dispute = transactionDispute();
		dispute.claim(MODERATOR, NOW);
		assertThat(dispute.getAssignedTo()).isEqualTo(MODERATOR);
		return dispute;
	}

	private static NewDispute request(DisputeType type, Subject subject) {
		return new NewDispute(type, subject, BUYER, SELLER, "ITEM_NOT_AS_DESCRIBED", "Screen is broken");
	}

}

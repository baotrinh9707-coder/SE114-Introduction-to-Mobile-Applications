package vn.edu.uit.nearby.nearby_backend.moderation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.AdminDisputeView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.Decision;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.OpenDispute;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.PartyDisputeView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.DisputeService.QueueFilter;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * UC-SP-02/03 and UC-AD-06 (FR-MD-07, FR-TX-09, BR-11) against PostgreSQL with the real
 * transaction, reputation and payment facades (plan D5–D7, R11–R13, R19).
 */
@IntegrationTest
class DisputeFlowIntegrationTests extends ModerationTestSupport {

	@Autowired
	DisputeService disputes;

	@Autowired
	SanctionService sanctions;

	private final UUID finance = UUID.randomUUID();

	private OpenDispute transactionDispute(UUID opener, UUID transactionId) {
		return new OpenDispute(opener, DisputeType.TRANSACTION, transactionId, null, null, "ITEM_NOT_AS_DESCRIBED",
				"Máy không lên nguồn", List.of());
	}

	private AdminDisputeView claimed(UUID disputeId) {
		return disputes.claim(moderator, disputeId, disputes.detail(disputeId).version());
	}

	private AdminDisputeView decide(UUID disputeId, DisputeOutcome outcome, Set<DisputeAction> actions) {
		long version = claimed(disputeId).version();
		return disputes.decide(disputeId, new Decision(moderator, version, outcome, actions, "Đã xem bằng chứng"));
	}

	private boolean reputationFrozen(UUID disputeId) {
		return jdbc.sql("SELECT count(*) FROM reputation_holds WHERE dispute_id = :id AND released_at IS NULL")
			.param("id", disputeId)
			.query(Long.class)
			.single() == 1;
	}

	@Nested
	@DisplayName("UC-SP-02: opening (plan R11, R12, D6)")
	class Opening {

		@Test
		@DisplayName("FR-TX-09: a dispute on an ACCEPTED transaction holds it and freezes reputation")
		void holdsTheTransaction() {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "ACCEPTED");

			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));

			assertThat(dispute.status()).isEqualTo(DisputeStatus.OPEN);
			assertThat(dispute.againstUserId()).isEqualTo(seller);
			assertThat(onHold(transactionId)).isTrue();
			assertThat(reputationFrozen(dispute.id())).isTrue();
		}

		@Test
		@DisplayName("R11: a second open dispute on the transaction is 409 DISPUTE_OPEN")
		void refusesSecondDispute() {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "ACCEPTED");
			disputes.open(transactionDispute(buyer, transactionId));

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> disputes.open(transactionDispute(seller, transactionId)));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.DISPUTE_OPEN);
		}

		@Test
		@DisplayName("FR-ID-18: a stranger gets 404 TRANSACTION_NOT_FOUND")
		void refusesStranger() {
			UUID transactionId = transaction(user(), user(), "ACCEPTED");

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> disputes.open(transactionDispute(user(), transactionId)));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.TRANSACTION_NOT_FOUND);
		}

		@Test
		@DisplayName("D6: 7 days after completion the window is closed (409 DISPUTE_WINDOW_CLOSED)")
		void refusesAfterTheWindow() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "COMPLETED");
			endedAt(transactionId, Instant.now().minus(Duration.ofDays(7)).minusSeconds(60));

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> disputes.open(transactionDispute(buyer, transactionId)));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.DISPUTE_WINDOW_CLOSED);
		}

		@Test
		@DisplayName("D6: inside 7 days of completion a dispute opens without a hold")
		void opensAfterCompletion() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "COMPLETED");
			endedAt(transactionId, Instant.now().minus(Duration.ofDays(6)));

			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));

			assertThat(dispute.status()).isEqualTo(DisputeStatus.OPEN);
			assertThat(onHold(transactionId)).isFalse();
		}

		@Test
		@DisplayName("a PAYMENT dispute needs a payment (400 VALIDATION_FAILED)")
		void paymentDisputeNeedsAPayment() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> disputes.open(new OpenDispute(buyer, DisputeType.PAYMENT, transactionId, null, null,
							"NOT_RECEIVED", "Chưa nhận tiền", List.of())));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.VALIDATION_FAILED);
		}

		@Test
		@DisplayName("evidence: photos are kept, and each party sees only their own")
		void keepsEvidencePerParty() {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "ACCEPTED");
			UUID photo = readyImage(buyer);
			PartyDisputeView dispute = disputes.open(new OpenDispute(buyer, DisputeType.TRANSACTION, transactionId,
					null, null, "ITEM_NOT_AS_DESCRIBED", "Vỡ màn hình", List.of(photo)));

			disputes.addEvidence(seller, dispute.id(), "Lúc giao còn nguyên", List.of());

			assertThat(disputes.ofParty(buyer, dispute.id()).myEvidence()).hasSize(1);
			assertThat(disputes.ofParty(seller, dispute.id()).myEvidence()).singleElement()
				.satisfies(item -> assertThat(item.text()).isEqualTo("Lúc giao còn nguyên"));
			assertThat(disputes.detail(dispute.id()).evidence()).hasSize(2);
		}

		@Test
		@DisplayName("OPEN → WITHDRAWN by the opener: the hold and the freeze end")
		void withdraws() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));

			PartyDisputeView withdrawn = disputes.withdraw(buyer, dispute.id());

			assertThat(withdrawn.status()).isEqualTo(DisputeStatus.WITHDRAWN);
			assertThat(onHold(transactionId)).isFalse();
			assertThat(reputationFrozen(dispute.id())).isFalse();
		}

	}

	@Nested
	@DisplayName("UC-AD-06: deciding (plan R13, D7)")
	class Deciding {

		@Test
		@DisplayName("E2: a party cannot claim the dispute (403 SAME_OPERATOR_FORBIDDEN)")
		void refusesPartyAsModerator() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> disputes.claim(buyer, dispute.id(), disputes.detail(dispute.id()).version()));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.SAME_OPERATOR_FORBIDDEN);
		}

		@Test
		@DisplayName("no money action: resolved at once, the transaction resumes, one DISPUTE_RESOLVED row")
		void resolvesWithoutMoney() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));

			AdminDisputeView resolved = decide(dispute.id(), DisputeOutcome.REJECTED, Set.of());

			assertThat(resolved.status()).isEqualTo(DisputeStatus.RESOLVED_REJECTED);
			assertThat(onHold(transactionId)).isFalse();
			assertThat(transactionStatus(transactionId)).isEqualTo("ACCEPTED");
			assertThat(reputationFrozen(dispute.id())).isFalse();
			assertThat(auditRows("DISPUTE_RESOLVED", dispute.id())).isOne();
		}

		@Test
		@DisplayName("steps 5–7: REFUND waits for Finance; the proposer cannot approve; Finance's approval "
				+ "cancels the ACCEPTED transaction")
		void refundsAfterApproval() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));

			AdminDisputeView proposed = decide(dispute.id(), DisputeOutcome.UPHELD, Set.of(DisputeAction.REFUND));

			assertThat(proposed.status()).isEqualTo(DisputeStatus.IN_REVIEW);
			assertThat(proposed.proposal()).isNotNull();
			assertThat(transactionStatus(transactionId)).isEqualTo("ACCEPTED");
			BusinessException same = catchThrowableOfType(BusinessException.class,
					() -> disputes.approve(moderator, dispute.id(), proposed.version()));
			assertThat(same.getCode()).isEqualTo(ErrorCodes.SAME_OPERATOR_FORBIDDEN);

			AdminDisputeView approved = disputes.approve(finance, dispute.id(), proposed.version());

			assertThat(approved.status()).isEqualTo(DisputeStatus.RESOLVED_UPHELD);
			assertThat(approved.approvedBy()).isEqualTo(finance);
			assertThat(approved.resolvedBy()).isEqualTo(moderator);
			assertThat(transactionStatus(transactionId)).isEqualTo("CANCELLED");
			assertThat(auditRows("DISPUTE_PROPOSED", dispute.id())).isOne();
			assertThat(auditRows("DISPUTE_PROPOSAL_APPROVED", dispute.id())).isOne();
		}

		@Test
		@DisplayName("RELEASE on an ACCEPTED transaction completes it once Finance approves")
		void releasesAfterApproval() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));
			AdminDisputeView proposed = decide(dispute.id(), DisputeOutcome.REJECTED, Set.of(DisputeAction.RELEASE));

			disputes.approve(finance, dispute.id(), proposed.version());

			assertThat(transactionStatus(transactionId)).isEqualTo("COMPLETED");
			assertThat(onHold(transactionId)).isFalse();
		}

		@Test
		@DisplayName("A4: Finance rejects the proposal with a reason; the moderator decides again")
		void rejectsProposal() {
			UUID buyer = user();
			UUID transactionId = transaction(buyer, user(), "ACCEPTED");
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transactionId));
			AdminDisputeView proposed = decide(dispute.id(), DisputeOutcome.UPHELD, Set.of(DisputeAction.REFUND));

			AdminDisputeView rejected = disputes.rejectProposal(finance, dispute.id(), proposed.version(),
					"Thiếu chứng từ");

			assertThat(rejected.status()).isEqualTo(DisputeStatus.IN_REVIEW);
			assertThat(rejected.proposal()).isNull();
			AdminDisputeView decided = disputes.decide(dispute.id(),
					new Decision(moderator, rejected.version(), DisputeOutcome.REJECTED, Set.of(), "Không đủ căn cứ"));
			assertThat(decided.status()).isEqualTo(DisputeStatus.RESOLVED_REJECTED);
		}

		@Test
		@DisplayName("R19: HIDE_REVIEW on a transaction dispute is 422 INVALID_DISPUTE_ACTION")
		void refusesActionOfAnotherType() {
			UUID buyer = user();
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transaction(buyer, user(), "ACCEPTED")));
			long version = claimed(dispute.id()).version();

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> disputes.decide(dispute.id(),
					new Decision(moderator, version, DisputeOutcome.UPHELD, Set.of(DisputeAction.HIDE_REVIEW), "x")));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.INVALID_DISPUTE_ACTION);
		}

		@Test
		@DisplayName("APPLY_PENALTY warns the other party (plan R13 reading R29)")
		void appliesPenalty() {
			UUID buyer = user();
			UUID seller = user();
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transaction(buyer, seller, "ACCEPTED")));

			decide(dispute.id(), DisputeOutcome.UPHELD, Set.of(DisputeAction.APPLY_PENALTY));

			assertThat(sanctions.mine(seller)).singleElement()
				.satisfies(sanction -> assertThat(sanction.type().name()).isEqualTo("WARNING"));
			assertThat(accountStatus(seller)).isEqualTo("ACTIVE");
		}

		@Test
		@DisplayName("plan R14: every transcript read writes DISPUTE_TRANSCRIPT_VIEWED")
		void auditsTranscript() {
			UUID buyer = user();
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transaction(buyer, user(), "ACCEPTED")));

			assertThat(disputes.transcript(moderator, dispute.id())).isEmpty();
			disputes.transcript(moderator, dispute.id());

			assertThat(auditRows("DISPUTE_TRANSCRIPT_VIEWED", dispute.id())).isEqualTo(2);
		}

		@Test
		@DisplayName("W07: the Finance queue lists disputes waiting for approval")
		void listsAwaitingApproval() {
			UUID buyer = user();
			PartyDisputeView dispute = disputes.open(transactionDispute(buyer, transaction(buyer, user(), "ACCEPTED")));
			decide(dispute.id(), DisputeOutcome.UPHELD, Set.of(DisputeAction.REFUND));

			List<AdminDisputeView> waiting = disputes.page(new QueueFilter(null, null, true), null, 100).items();

			assertThat(waiting).extracting(AdminDisputeView::id).contains(dispute.id());
			assertThat(waiting).allMatch(item -> item.proposal() != null);
		}

		@Test
		@DisplayName("UC-AD-06 step 1 / R30: PAYMENT with held money first, then oldest; the cursor crosses the "
				+ "ranks")
		void ordersPaymentFirst() {
			UUID buyer = user();
			UUID older = disputes.open(transactionDispute(buyer, transaction(buyer, user(), "ACCEPTED"))).id();
			UUID newer = disputes.open(transactionDispute(buyer, transaction(buyer, user(), "ACCEPTED"))).id();
			UUID payment = disputes.open(transactionDispute(buyer, transaction(buyer, user(), "ACCEPTED"))).id();
			jdbc.sql("UPDATE disputes SET type = 'PAYMENT', payment_id = :payment WHERE id = :id")
				.param("payment", UUID.randomUUID())
				.param("id", payment)
				.update();

			List<UUID> order = new ArrayList<>();
			String cursor = null;
			do {
				CursorPage<AdminDisputeView> page = disputes.page(new QueueFilter(null, null, null), cursor, 7);
				page.items().forEach(item -> order.add(item.id()));
				cursor = page.nextCursor();
			}
			while (cursor != null);

			assertThat(order).doesNotHaveDuplicates();
			assertThat(order.indexOf(payment)).isLessThan(order.indexOf(older));
			assertThat(order.indexOf(older)).isLessThan(order.indexOf(newer));
		}

	}

	@Nested
	@DisplayName("UC-SP-03 / TX-W3: a contested no-show (plan D5)")
	class NoShow {

		@Test
		@DisplayName("the absent party contests: appointment DISPUTED, transaction held; REJECTED confirms the no-show")
		void contestRejected() {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "ACCEPTED");
			UUID appointment = noShowReported(transactionId, buyer, seller);

			PartyDisputeView dispute = disputes.open(new OpenDispute(seller, DisputeType.NO_SHOW, null, null,
					appointment, "WAS_PRESENT", "Tôi có mặt, có ảnh", List.of()));

			assertThat(dispute.againstUserId()).isEqualTo(buyer);
			assertThat(appointmentStatus(appointment)).isEqualTo("DISPUTED");
			assertThat(onHold(transactionId)).isTrue();

			decide(dispute.id(), DisputeOutcome.REJECTED, Set.of());

			assertThat(appointmentStatus(appointment)).isEqualTo("NO_SHOW_CONFIRMED");
		}

		@Test
		@DisplayName("UPHELD (the contester was right): the no-show is not confirmed (reading R27)")
		void contestUpheld() {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "ACCEPTED");
			UUID appointment = noShowReported(transactionId, buyer, seller);
			PartyDisputeView dispute = disputes.open(new OpenDispute(seller, DisputeType.NO_SHOW, null, null,
					appointment, "WAS_PRESENT", "Tôi có mặt", List.of()));

			decide(dispute.id(), DisputeOutcome.UPHELD, Set.of(DisputeAction.RESTORE_SCORE));

			assertThat(appointmentStatus(appointment)).isEqualTo("DISPUTED");
			assertThat(disputes.detail(dispute.id()).reputationReversed()).isTrue();
		}

		@Test
		@DisplayName("only the reported party can contest")
		void reporterCannotContest() {
			UUID buyer = user();
			UUID seller = user();
			UUID appointment = noShowReported(transaction(buyer, seller, "ACCEPTED"), buyer, seller);

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> disputes.open(new OpenDispute(buyer, DisputeType.NO_SHOW, null, null, appointment,
							"WAS_PRESENT", "x", List.of())));

			assertThat(error).isNotNull();
			assertThat(appointmentStatus(appointment)).isEqualTo("NO_SHOW_REPORTED");
		}

	}

	@Nested
	@DisplayName("UC-SP-02: a review dispute (FR-MD-07 'đóng băng ảnh hưởng uy tín')")
	class ReviewDispute {

		@Test
		@DisplayName("the reviewee disputes; HIDE_REVIEW hides the review")
		void hidesReview() {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "COMPLETED");
			UUID review = publishedReview(transactionId, buyer, seller, Instant.now().minus(Duration.ofDays(1)));
			PartyDisputeView dispute = disputes.open(new OpenDispute(seller, DisputeType.REVIEW, null, review, null,
					"UNFAIR_REVIEW", "Đánh giá sai sự thật", List.of()));

			assertThat(dispute.againstUserId()).isEqualTo(buyer);
			assertThat(reputationFrozen(dispute.id())).isTrue();

			decide(dispute.id(), DisputeOutcome.UPHELD, Set.of(DisputeAction.HIDE_REVIEW));

			assertThat(reviewStatus(review)).isEqualTo("HIDDEN");
			assertThat(reputationFrozen(dispute.id())).isFalse();
		}

		@Test
		@DisplayName("the review's author cannot dispute it (404 REVIEW_NOT_FOUND)")
		void authorCannotDispute() {
			UUID buyer = user();
			UUID seller = user();
			UUID transactionId = transaction(buyer, seller, "COMPLETED");
			UUID review = publishedReview(transactionId, buyer, seller, Instant.now());

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> disputes
				.open(new OpenDispute(buyer, DisputeType.REVIEW, null, review, null, "UNFAIR_REVIEW", "x", List.of())));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.REVIEW_NOT_FOUND);
		}

	}

}

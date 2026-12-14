package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.AdminAudit;
import vn.edu.uit.nearby.nearby_backend.identity.AuditRecord;
import vn.edu.uit.nearby.nearby_backend.identity.UserSummaries;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeOpened;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeResolved;
import vn.edu.uit.nearby.nearby_backend.moderation.DisputeWithdrawn;
import vn.edu.uit.nearby.nearby_backend.moderation.TradeTranscripts;
import vn.edu.uit.nearby.nearby_backend.moderation.TradeTranscripts.TranscriptLine;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.Dispute;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeActions;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeProposal;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeResolution;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeType;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeWindow;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.NewDispute;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.NewDispute.Subject;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.ResolutionStep;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.NewSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Sanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.DisputeEvidenceStore;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.DisputeEvidenceStore.EvidenceItem;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.DisputeRepository;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.Keyset;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentLookup;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentLookup.PaymentSummary;
import vn.edu.uit.nearby.nearby_backend.payment.RefundReason;
import vn.edu.uit.nearby.nearby_backend.payment.RefundRequests;
import vn.edu.uit.nearby.nearby_backend.reputation.ModeratedReview;
import vn.edu.uit.nearby.nearby_backend.reputation.ModerationPenalties;
import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewModeration;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;
import vn.edu.uit.nearby.nearby_backend.transaction.DisputeSettlement;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionHold;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionHold.NoShowContest;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * UC-SP-02/03 (FR-MD-07, A35) and UC-AD-06 (W07): a party opens a dispute about a
 * transaction, a payment, a no-show or a review; the transaction is held and the
 * reputation effect frozen while it is open (FR-TX-09, BR-11, plan R12); a moderator
 * decides, and a money action waits for a Finance approval by another person (D7). The
 * outcome is applied once, in the deciding transaction (plan R13).
 */
@Service
@Transactional
public class DisputeService {

	static final String DISPUTE_TARGET = "DISPUTE";

	static final String TEXT = "TEXT";

	static final String IMAGE = "IMAGE";

	/** C-27: at most 5 evidence images on a dispute and on each added evidence. */
	static final int MAX_EVIDENCE_IMAGES = 5;

	private static final String STATUS = "status";

	private static final String ACTIONS = "actions";

	private static final String OUTCOME = "outcome";

	private static final String PUBLISHED = "PUBLISHED";

	private static final String RELEASED = "RELEASED";

	private static final String HOLD_REASON = "DISPUTE";

	private final DisputeRepository disputes;

	private final DisputeEvidenceStore evidenceItems;

	private final EvidenceImageService evidenceImages;

	private final TransactionLookup transactions;

	private final TransactionHold holds;

	private final PaymentLookup payments;

	private final RefundRequests refunds;

	private final ReviewModeration reviews;

	private final ModerationPenalties penalties;

	private final SanctionService sanctions;

	private final TradeTranscripts transcripts;

	private final UserSummaries users;

	private final ModerationParameters parameters;

	private final AdminAudit audit;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	DisputeService(DisputeRepository disputes, DisputeEvidenceStore evidenceItems, EvidenceImageService evidenceImages,
			TransactionLookup transactions, TransactionHold holds, PaymentLookup payments, RefundRequests refunds,
			ReviewModeration reviews, ModerationPenalties penalties, SanctionService sanctions,
			TradeTranscripts transcripts, UserSummaries users, ModerationParameters parameters, AdminAudit audit,
			ApplicationEventPublisher events, Clock clock) {
		this.disputes = disputes;
		this.evidenceItems = evidenceItems;
		this.evidenceImages = evidenceImages;
		this.transactions = transactions;
		this.holds = holds;
		this.payments = payments;
		this.refunds = refunds;
		this.reviews = reviews;
		this.penalties = penalties;
		this.sanctions = sanctions;
		this.transcripts = transcripts;
		this.users = users;
		this.parameters = parameters;
		this.audit = audit;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * A35 (FR-MD-07 "Loại, lý do, bằng chứng").
	 *
	 * @param transactionId for TRANSACTION and PAYMENT
	 * @param reviewId for REVIEW
	 * @param appointmentId for NO_SHOW
	 */
	public record OpenDispute(UUID userId, DisputeType type, @Nullable UUID transactionId, @Nullable UUID reviewId,
			@Nullable UUID appointmentId, @Nullable String reasonCode, @Nullable String description,
			List<UUID> evidenceImageIds) {

		public OpenDispute {
			evidenceImageIds = List.copyOf(evidenceImageIds);
		}

	}

	/**
	 * @param url a short-lived link to the cleaned photo of an IMAGE item
	 */
	public record EvidenceView(UUID id, UUID submittedBy, String kind, @Nullable String text, @Nullable String url,
			Instant createdAt) {

	}

	/**
	 * What a party sees (A35): only their own evidence (plan D9), never the moderator.
	 */
	public record PartyDisputeView(UUID id, DisputeType type, UUID transactionId, @Nullable UUID reviewId,
			@Nullable UUID appointmentId, UUID raisedBy, UUID againstUserId, String reasonCode, String description,
			DisputeStatus status, List<DisputeAction> resolutionActions, @Nullable String resolutionNote,
			Instant createdAt, @Nullable Instant resolvedAt, @Nullable Instant withdrawnAt,
			List<EvidenceView> myEvidence) {

	}

	/**
	 * A proposal waiting for Finance (UC-AD-06 steps 5–7).
	 */
	public record ProposalView(DisputeOutcome outcome, List<DisputeAction> actions, String note, UUID proposedBy,
			Instant proposedAt) {

	}

	/**
	 * What W07 shows a moderator or Finance.
	 */
	public record AdminDisputeView(UUID id, DisputeType type, UUID transactionId, @Nullable UUID reviewId,
			@Nullable UUID appointmentId, @Nullable UUID paymentId, UUID raisedBy, @Nullable String raisedByName,
			UUID againstUserId, @Nullable String againstUserName, String reasonCode, String description,
			DisputeStatus status, @Nullable UUID assignedTo, @Nullable ProposalView proposal,
			List<DisputeAction> resolutionActions, @Nullable String resolutionNote, @Nullable UUID resolvedBy,
			@Nullable UUID approvedBy, boolean reputationReversed, Instant createdAt, @Nullable Instant resolvedAt,
			@Nullable Instant withdrawnAt, long version, @Nullable TransactionSnapshot transaction,
			@Nullable PaymentSummary payment, List<EvidenceView> evidence) {

	}

	/**
	 * W07 filters; null means any.
	 *
	 * @param awaitingApproval true for the Finance queue
	 */
	public record QueueFilter(@Nullable DisputeStatus status, @Nullable DisputeType type,
			@Nullable Boolean awaitingApproval) {

	}

	/**
	 * UC-AD-06 step 4.
	 */
	public record Decision(UUID moderatorId, long version, DisputeOutcome outcome, Set<DisputeAction> actions,
			@Nullable String note) {

		public Decision {
			actions = Set.copyOf(actions);
		}

	}

	// ---- parties (A35) ----

	/**
	 * UC-SP-02 / UC-SP-03 steps 1–6.
	 * @throws ConflictException 409 {@code DISPUTE_OPEN} (R11),
	 * {@code DISPUTE_WINDOW_CLOSED} (D6)
	 * @throws ResourceNotFoundException 404 for an object the user is not a party of
	 */
	public PartyDisputeView open(OpenDispute request) {
		Instant now = clock.instant();
		Opening opening = switch (request.type()) {
			case TRANSACTION, PAYMENT -> transactionOpening(request);
			case REVIEW -> reviewOpening(request);
			case NO_SHOW -> noShowOpening(request);
		};
		List<String> keys = evidenceImages.usableKeys(request.userId(), request.evidenceImageIds(), MAX_EVIDENCE_IMAGES,
				"evidenceImageIds");
		Dispute dispute = disputes
			.saveAndFlush(
					Dispute.open(
							new NewDispute(request.type(), opening.subject(), request.userId(), opening.againstUserId(),
									String.valueOf(request.reasonCode()), request.description()),
							opening.window(), now));
		addImages(dispute, request.userId(), request.evidenceImageIds(), keys, now);
		holdWhileOpen(dispute, request.userId());
		events.publishEvent(new DisputeOpened(dispute.getId(), dispute.getType().name(), dispute.getTransactionId(),
				dispute.getRaisedBy(), dispute.getAgainstUserId(), now));
		return partyViewOf(dispute, request.userId());
	}

	@Transactional(readOnly = true)
	public CursorPage<PartyDisputeView> mine(UUID userId, @Nullable String cursor, @Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		Keyset before = Keyset.newestFirst(Cursor.decode(cursor).orElse(null));
		List<Dispute> fetched = disputes.findOfParty(userId, before.at(), before.id(), PageRequest.ofSize(limit + 1));
		return CursorPage.of(fetched, limit, dispute -> new Cursor(dispute.getCreatedAt(), dispute.getId()))
			.map(dispute -> partyViewOf(dispute, userId));
	}

	/**
	 * @throws ResourceNotFoundException {@code DISPUTE_NOT_FOUND} unless a party
	 * (FR-ID-18)
	 */
	@Transactional(readOnly = true)
	public PartyDisputeView ofParty(UUID userId, UUID disputeId) {
		return partyViewOf(partyDispute(userId, disputeId), userId);
	}

	/**
	 * FR-MD-07 "bằng chứng": a party adds a note or photos while the dispute is open.
	 * @throws ConflictException 409 {@code DISPUTE_STATUS_CONFLICT} once decided or
	 * withdrawn
	 */
	public PartyDisputeView addEvidence(UUID userId, UUID disputeId, @Nullable String text, List<UUID> imageIds) {
		Dispute dispute = disputes.findLockedById(disputeId)
			.filter(found -> found.isParty(userId))
			.orElseThrow(DisputeService::notFound);
		addEvidenceItems(dispute, userId, text, imageIds);
		return partyViewOf(dispute, userId);
	}

	/**
	 * {@code tab:sm-moderation} "OPEN → WITHDRAWN": the hold and the freeze end; a
	 * withdrawn no-show contest leaves the no-show confirmed.
	 */
	public PartyDisputeView withdraw(UUID userId, UUID disputeId) {
		Dispute dispute = disputes.findLockedById(disputeId)
			.filter(found -> found.isParty(userId))
			.orElseThrow(DisputeService::notFound);
		Instant now = clock.instant();
		dispute.withdraw(userId, now);
		disputes.saveAndFlush(dispute);
		if (dispute.getType() == DisputeType.NO_SHOW && dispute.getAppointmentId() != null) {
			holds.settleNoShow(dispute.getAppointmentId(), true);
		}
		holds.resume(dispute.getTransactionId(), userId, HOLD_REASON);
		penalties.unfreeze(dispute.getId(), dispute.getTransactionId());
		events.publishEvent(new DisputeWithdrawn(dispute.getId(), dispute.getType().name(), dispute.getTransactionId(),
				dispute.getRaisedBy(), dispute.getAgainstUserId(), now));
		return partyViewOf(dispute, userId);
	}

	// ---- staff (W07) ----

	/**
	 * W07: undecided PAYMENT disputes with held money first, then oldest first (plan
	 * R30).
	 */
	@Transactional(readOnly = true)
	public CursorPage<AdminDisputeView> page(QueueFilter filter, @Nullable String cursor,
			@Nullable Integer requestedLimit) {
		int limit = CursorPage.clampLimit(requestedLimit);
		Cursor last = Cursor.decode(cursor).orElse(null);
		Keyset after = Keyset.oldestFirst(last);
		int afterRank = last == null ? -1 : disputes.queueRankOf(last.id()).orElse(1);
		List<Dispute> fetched = disputes.findQueuePage(filter.status(), filter.type(),
				Boolean.TRUE.equals(filter.awaitingApproval()), afterRank, after.at(), after.id(),
				PageRequest.ofSize(limit + 1));
		Map<UUID, String> names = namesOf(fetched);
		return CursorPage.of(fetched, limit, dispute -> new Cursor(dispute.getCreatedAt(), dispute.getId()))
			.map(dispute -> adminViewOf(dispute, false, names));
	}

	@Transactional(readOnly = true)
	public AdminDisputeView detail(UUID disputeId) {
		return adminViewOf(disputes.findById(disputeId).orElseThrow(DisputeService::notFound), true);
	}

	/**
	 * FR-MD-07, plan R14: the chat of the two parties about the listing; every read is
	 * audited ({@code DISPUTE_TRANSCRIPT_VIEWED}, {@code tab:audit}).
	 */
	public List<TranscriptLine> transcript(UUID staffId, UUID disputeId) {
		Dispute dispute = disputes.findById(disputeId).orElseThrow(DisputeService::notFound);
		TransactionSnapshot transaction = transactions.find(dispute.getTransactionId())
			.orElseThrow(DisputeService::notFound);
		audit.record(AuditRecord.of(staffId, ModerationAuditAction.DISPUTE_TRANSCRIPT_VIEWED.name(), DISPUTE_TARGET,
				disputeId));
		return transcripts.transcriptOf(transaction.listingId(), transaction.buyerId(), transaction.sellerId());
	}

	/**
	 * UC-AD-06 step 2: OPEN → IN_REVIEW.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * 403 {@code SAME_OPERATOR_FORBIDDEN} for a party (E2)
	 */
	public AdminDisputeView claim(UUID moderatorId, UUID disputeId, long version) {
		Dispute dispute = locked(disputeId, version);
		dispute.claim(moderatorId, clock.instant());
		audit
			.record(AuditRecord.of(moderatorId, ModerationAuditAction.DISPUTE_CLAIMED.name(), DISPUTE_TARGET, disputeId)
				.withBefore(Map.of(STATUS, DisputeStatus.OPEN.name()))
				.withAfter(Map.of(STATUS, dispute.getStatus().name(), "assignedTo", moderatorId.toString())));
		return adminViewOf(disputes.saveAndFlush(dispute), true);
	}

	/**
	 * A moderator attaches evidence of their own (a call note, a photo they received).
	 */
	public AdminDisputeView addStaffEvidence(UUID moderatorId, UUID disputeId, @Nullable String text,
			List<UUID> imageIds) {
		Dispute dispute = disputes.findLockedById(disputeId).orElseThrow(DisputeService::notFound);
		addEvidenceItems(dispute, moderatorId, text, imageIds);
		audit.record(AuditRecord
			.of(moderatorId, ModerationAuditAction.DISPUTE_EVIDENCE_ADDED.name(), DISPUTE_TARGET, disputeId)
			.withAfter(Map.of("images", imageIds.size(), "text", text != null && !text.isBlank())));
		return adminViewOf(dispute, true);
	}

	/**
	 * UC-AD-06 steps 4–7: without a money action the outcome applies now; with REFUND or
	 * RELEASE it waits for Finance.
	 * @throws ConflictException 409 {@code PAYMENT_ALREADY_RELEASED} when REFUND is
	 * proposed for money already paid out (E3)
	 */
	public AdminDisputeView decide(UUID disputeId, Decision decision) {
		Dispute dispute = locked(disputeId, decision.version());
		Instant now = clock.instant();
		ResolutionStep step = dispute.resolve(
				new DisputeResolution(decision.moderatorId(), decision.outcome(), decision.actions(), decision.note()),
				now);
		if (step == ResolutionStep.AWAITING_APPROVAL) {
			DisputeProposal proposal = dispute.proposal().orElseThrow();
			requireRefundable(dispute, proposal.actions());
			audit.record(AuditRecord
				.of(decision.moderatorId(), ModerationAuditAction.DISPUTE_PROPOSED.name(), DISPUTE_TARGET, disputeId)
				.withAfter(Map.of(OUTCOME, proposal.outcome().name(), ACTIONS, namesOf(proposal.actions())))
				.withReason(proposal.note()));
			return adminViewOf(disputes.saveAndFlush(dispute), true);
		}
		Optional<UUID> sanctionId = applyOutcome(dispute, decision.moderatorId(), now);
		audit.record(
				resolvedRecord(dispute, decision.moderatorId(), ModerationAuditAction.DISPUTE_RESOLVED, sanctionId));
		publishResolved(dispute, now);
		return adminViewOf(disputes.saveAndFlush(dispute), true);
	}

	/**
	 * UC-AD-06 step 7: Finance approves the proposal; the outcome applies now.
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException
	 * 403 {@code SAME_OPERATOR_FORBIDDEN} for the proposer or a party (E2)
	 */
	public AdminDisputeView approve(UUID financeId, UUID disputeId, long version) {
		Dispute dispute = locked(disputeId, version);
		DisputeActions proposed = dispute.proposal()
			.map(DisputeProposal::actions)
			.orElseThrow(() -> noProposal(dispute));
		requireRefundable(dispute, proposed);
		Instant now = clock.instant();
		dispute.approveProposal(financeId, now);
		Optional<UUID> sanctionId = applyOutcome(dispute, Objects.requireNonNull(dispute.getResolvedBy()), now);
		audit.record(resolvedRecord(dispute, financeId, ModerationAuditAction.DISPUTE_PROPOSAL_APPROVED, sanctionId));
		publishResolved(dispute, now);
		return adminViewOf(disputes.saveAndFlush(dispute), true);
	}

	/**
	 * UC-AD-06 A4: Finance refuses the proposal with a reason; the moderator decides
	 * again.
	 */
	public AdminDisputeView rejectProposal(UUID financeId, UUID disputeId, long version, @Nullable String reason) {
		Dispute dispute = locked(disputeId, version);
		DisputeProposal proposal = dispute.proposal().orElseThrow(() -> noProposal(dispute));
		dispute.rejectProposal(financeId, reason, clock.instant());
		audit.record(AuditRecord
			.of(financeId, ModerationAuditAction.DISPUTE_PROPOSAL_REJECTED.name(), DISPUTE_TARGET, disputeId)
			.withBefore(Map.of(OUTCOME, proposal.outcome().name(), ACTIONS, namesOf(proposal.actions())))
			.withReason(reason == null ? null : reason.strip()));
		return adminViewOf(disputes.saveAndFlush(dispute), true);
	}

	// ---- opening rules (D6, R11) ----

	private record Opening(Subject subject, UUID againstUserId, DisputeWindow window) {

	}

	private Opening transactionOpening(OpenDispute request) {
		TransactionSnapshot transaction = partyTransaction(require(request.transactionId(), "transactionId"),
				request.userId());
		requireNoOpenOnTransaction(transaction.id());
		Optional<PaymentSummary> payment = payments.latestForTransaction(transaction.id());
		if (request.type() == DisputeType.PAYMENT && payment.isEmpty()) {
			throw InvalidRequestException.invalidField("type", "the transaction has no payment to dispute");
		}
		return new Opening(Subject.transaction(transaction.id(), payment.map(PaymentSummary::paymentId).orElse(null)),
				otherParty(transaction, request.userId()), windowOf(transaction));
	}

	private Opening reviewOpening(OpenDispute request) {
		UUID reviewId = require(request.reviewId(), "reviewId");
		ModeratedReview review = reviews.find(reviewId)
			.filter(found -> PUBLISHED.equals(found.status()) && found.revieweeId().equals(request.userId()))
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.REVIEW_NOT_FOUND, "Review not found."));
		if (disputes.existsOpenOnReview(reviewId)) {
			throw disputeOpen();
		}
		Instant publishedAt = review.publishedAt() == null ? review.createdAt() : review.publishedAt();
		return new Opening(new Subject(review.transactionId(), reviewId, null, null), review.reviewerId(),
				DisputeWindow.after(publishedAt, parameters.disputeWindow()));
	}

	private Opening noShowOpening(OpenDispute request) {
		UUID appointmentId = require(request.appointmentId(), "appointmentId");
		NoShowContest contest = holds.contestNoShow(appointmentId, request.userId());
		requireNoOpenOnTransaction(contest.transactionId());
		Optional<PaymentSummary> payment = payments.latestForTransaction(contest.transactionId());
		return new Opening(
				new Subject(contest.transactionId(), null, appointmentId,
						payment.map(PaymentSummary::paymentId).orElse(null)),
				contest.reporterId(), DisputeWindow.until(contest.contestDeadlineAt()));
	}

	private DisputeWindow windowOf(TransactionSnapshot transaction) {
		return switch (transaction.status()) {
			case TransactionSnapshot.ACCEPTED -> DisputeWindow.whileTransactionOpen();
			case TransactionSnapshot.COMPLETED ->
				DisputeWindow.after(Objects.requireNonNull(transaction.completedAt()), parameters.disputeWindow());
			case TransactionSnapshot.CANCELLED ->
				DisputeWindow.after(Objects.requireNonNull(transaction.cancelledAt()), parameters.disputeWindow());
			default -> throw new ConflictException(ErrorCodes.DISPUTE_WINDOW_CLOSED,
					"A dispute is opened for an accepted, completed or cancelled transaction.",
					Map.of(STATUS, transaction.status()));
		};
	}

	private TransactionSnapshot partyTransaction(UUID transactionId, UUID userId) {
		return transactions.find(transactionId)
			.filter(found -> found.isParty(userId))
			.orElseThrow(
					() -> new ResourceNotFoundException(ErrorCodes.TRANSACTION_NOT_FOUND, "Transaction not found."));
	}

	private static UUID otherParty(TransactionSnapshot transaction, UUID userId) {
		return transaction.buyerId().equals(userId) ? transaction.sellerId() : transaction.buyerId();
	}

	private void requireNoOpenOnTransaction(UUID transactionId) {
		if (disputes.existsOpenOnTransaction(transactionId)) {
			throw disputeOpen();
		}
	}

	/**
	 * Plan R12: a held transaction cannot be confirmed or cancelled; the reputation
	 * effect of the transaction or review waits for the decision.
	 */
	private void holdWhileOpen(Dispute dispute, UUID openerId) {
		if (dispute.getType() != DisputeType.REVIEW) {
			transactions.find(dispute.getTransactionId())
				.filter(transaction -> TransactionSnapshot.ACCEPTED.equals(transaction.status())
						&& !transaction.onHold())
				.ifPresent(transaction -> holds.hold(transaction.id(), openerId, HOLD_REASON));
		}
		penalties.freeze(dispute.getId(), dispute.getTransactionId());
	}

	// ---- outcome (R13) ----

	/**
	 * @return the WARNING issued by APPLY_PENALTY, if any
	 */
	private Optional<UUID> applyOutcome(Dispute dispute, UUID moderatorId, Instant now) {
		DisputeActions actions = dispute.resolutionActions();
		String note = Objects.requireNonNull(dispute.getResolutionNote());
		settleTransaction(dispute, actions, moderatorId, note);
		if (dispute.getType() == DisputeType.NO_SHOW && dispute.getAppointmentId() != null) {
			holds.settleNoShow(dispute.getAppointmentId(), dispute.getStatus() == DisputeStatus.RESOLVED_REJECTED);
		}
		penalties.unfreeze(dispute.getId(), dispute.getTransactionId());
		if (actions.contains(DisputeAction.RESTORE_SCORE) && dispute.markReputationReversed(now)) {
			penalties.reverse(dispute.getTransactionId(),
					dispute.getType() == DisputeType.NO_SHOW ? PenaltyKind.NO_SHOW : PenaltyKind.LATE_CANCEL);
		}
		if (actions.contains(DisputeAction.HIDE_REVIEW) && dispute.getReviewId() != null) {
			reviews.hide(dispute.getReviewId(), moderatorId, note);
		}
		if (actions.contains(DisputeAction.APPLY_PENALTY)) {
			Sanction warning = sanctions.issueUnaudited(new NewSanction(dispute.getAgainstUserId(),
					SanctionType.WARNING, null, limited(note, Sanction.MAX_REASON_LENGTH), null, moderatorId));
			return Optional.of(warning.getId());
		}
		return Optional.empty();
	}

	private void settleTransaction(Dispute dispute, DisputeActions actions, UUID moderatorId, String note) {
		boolean accepted = transactions.find(dispute.getTransactionId())
			.map(transaction -> TransactionSnapshot.ACCEPTED.equals(transaction.status()))
			.orElse(false);
		if (actions.contains(DisputeAction.REFUND)) {
			if (accepted) {
				holds.settle(dispute.getTransactionId(), DisputeSettlement.CANCEL, moderatorId, note);
			}
			else {
				refunds.request(dispute.getTransactionId(), RefundReason.DISPUTE_UPHELD, moderatorId);
			}
		}
		else if (actions.contains(DisputeAction.RELEASE) && accepted) {
			holds.settle(dispute.getTransactionId(), DisputeSettlement.COMPLETE, moderatorId, note);
		}
		else if (accepted) {
			holds.settle(dispute.getTransactionId(), DisputeSettlement.RESUME, moderatorId, note);
		}
	}

	/**
	 * UC-AD-06 E3, checked when REFUND is proposed and again when it is approved.
	 */
	private void requireRefundable(Dispute dispute, DisputeActions actions) {
		if (!actions.contains(DisputeAction.REFUND)) {
			return;
		}
		payments.latestForTransaction(dispute.getTransactionId())
			.filter(payment -> RELEASED.equals(payment.status()))
			.ifPresent(payment -> {
				throw new ConflictException(ErrorCodes.PAYMENT_ALREADY_RELEASED,
						"The money was already paid out to the seller.",
						Map.of("paymentId", payment.paymentId().toString()));
			});
	}

	private void publishResolved(Dispute dispute, Instant now) {
		DisputeOutcome outcome = dispute.getStatus() == DisputeStatus.RESOLVED_UPHELD ? DisputeOutcome.UPHELD
				: DisputeOutcome.REJECTED;
		events.publishEvent(new DisputeResolved(dispute.getId(), dispute.getType().name(), dispute.getTransactionId(),
				dispute.getRaisedBy(), dispute.getAgainstUserId(), outcome.name(), namesOf(dispute.resolutionActions()),
				String.valueOf(dispute.getResolutionNote()), now));
	}

	private static AuditRecord resolvedRecord(Dispute dispute, UUID actorId, ModerationAuditAction action,
			Optional<UUID> sanctionId) {
		Map<String, Object> after = new HashMap<>();
		after.put(STATUS, dispute.getStatus().name());
		after.put(ACTIONS, namesOf(dispute.resolutionActions()));
		sanctionId.ifPresent(id -> after.put("sanctionId", id.toString()));
		return AuditRecord.of(actorId, action.name(), DISPUTE_TARGET, dispute.getId())
			.withBefore(Map.of(STATUS, DisputeStatus.IN_REVIEW.name()))
			.withAfter(after)
			.withReason(dispute.getResolutionNote());
	}

	// ---- evidence ----

	private void addEvidenceItems(Dispute dispute, UUID submittedBy, @Nullable String text, List<UUID> imageIds) {
		if (!dispute.getStatus().isOpen()) {
			throw new ConflictException(ErrorCodes.DISPUTE_STATUS_CONFLICT, "The dispute is no longer open.",
					Map.of(STATUS, dispute.getStatus().name()));
		}
		String note = text == null ? "" : text.strip();
		if (note.isEmpty() && imageIds.isEmpty()) {
			throw InvalidRequestException.invalidField("text", "add a note or at least one image");
		}
		if (note.length() > Dispute.MAX_NOTE_LENGTH) {
			throw InvalidRequestException.invalidField("text",
					"must be at most " + Dispute.MAX_NOTE_LENGTH + " characters");
		}
		Instant now = clock.instant();
		List<String> keys = evidenceImages.usableKeys(submittedBy, imageIds, MAX_EVIDENCE_IMAGES, "imageIds");
		if (!note.isEmpty()) {
			evidenceItems
				.insert(new EvidenceItem(UUID.randomUUID(), dispute.getId(), submittedBy, TEXT, note, null, now));
		}
		addImages(dispute, submittedBy, imageIds, keys, now);
	}

	private void addImages(Dispute dispute, UUID submittedBy, List<UUID> imageIds, List<String> keys, Instant now) {
		for (String key : keys) {
			evidenceItems
				.insert(new EvidenceItem(UUID.randomUUID(), dispute.getId(), submittedBy, IMAGE, null, key, now));
		}
		evidenceImages.markAttached(imageIds, EvidenceImageService.DISPUTE, dispute.getId());
	}

	// ---- views ----

	private Dispute partyDispute(UUID userId, UUID disputeId) {
		return disputes.findById(disputeId)
			.filter(found -> found.isParty(userId))
			.orElseThrow(DisputeService::notFound);
	}

	private Dispute locked(UUID disputeId, long version) {
		Dispute dispute = disputes.findLockedById(disputeId).orElseThrow(DisputeService::notFound);
		dispute.requireVersion(version);
		return dispute;
	}

	private PartyDisputeView partyViewOf(Dispute dispute, UUID userId) {
		List<EvidenceView> mine = evidenceItems.ofDispute(dispute.getId())
			.stream()
			.filter(item -> item.submittedBy().equals(userId))
			.map(this::evidenceViewOf)
			.toList();
		return new PartyDisputeView(dispute.getId(), dispute.getType(), dispute.getTransactionId(),
				dispute.getReviewId(), dispute.getAppointmentId(), dispute.getRaisedBy(), dispute.getAgainstUserId(),
				dispute.getReasonCode(), dispute.getDescription(), dispute.getStatus(),
				listOf(dispute.resolutionActions()), dispute.getResolutionNote(), dispute.getCreatedAt(),
				dispute.getResolvedAt(), dispute.getWithdrawnAt(), mine);
	}

	private AdminDisputeView adminViewOf(Dispute dispute, boolean withDetail) {
		return adminViewOf(dispute, withDetail, namesOf(List.of(dispute)));
	}

	/**
	 * UI-G3: the two parties' names in one batch for a W07 page.
	 */
	private Map<UUID, String> namesOf(List<Dispute> page) {
		return users.displayNamesOf(page.stream()
			.flatMap(dispute -> Stream.of(dispute.getRaisedBy(), dispute.getAgainstUserId()))
			.toList());
	}

	private AdminDisputeView adminViewOf(Dispute dispute, boolean withDetail, Map<UUID, String> names) {
		ProposalView proposal = dispute.proposal()
			.map(found -> new ProposalView(found.outcome(), listOf(found.actions()), found.note(), found.proposedBy(),
					found.proposedAt()))
			.orElse(null);
		List<EvidenceView> evidence = withDetail
				? evidenceItems.ofDispute(dispute.getId()).stream().map(this::evidenceViewOf).toList() : List.of();
		return new AdminDisputeView(dispute.getId(), dispute.getType(), dispute.getTransactionId(),
				dispute.getReviewId(), dispute.getAppointmentId(), dispute.getPaymentId(), dispute.getRaisedBy(),
				names.get(dispute.getRaisedBy()), dispute.getAgainstUserId(), names.get(dispute.getAgainstUserId()),
				dispute.getReasonCode(), dispute.getDescription(), dispute.getStatus(), dispute.getAssignedTo(),
				proposal, listOf(dispute.resolutionActions()), dispute.getResolutionNote(), dispute.getResolvedBy(),
				dispute.getApprovedBy(), dispute.isReputationReversed(), dispute.getCreatedAt(),
				dispute.getResolvedAt(), dispute.getWithdrawnAt(), dispute.getVersion(),
				withDetail ? transactions.find(dispute.getTransactionId()).orElse(null) : null,
				withDetail ? payments.latestForTransaction(dispute.getTransactionId()).orElse(null) : null, evidence);
	}

	private EvidenceView evidenceViewOf(EvidenceItem item) {
		String key = item.objectKey();
		return new EvidenceView(item.id(), item.submittedBy(), item.kind(), item.text(),
				key == null ? null : evidenceImages.linkOf(key), item.createdAt());
	}

	private static List<DisputeAction> listOf(DisputeActions actions) {
		return actions.actions().stream().sorted().toList();
	}

	private static List<String> namesOf(DisputeActions actions) {
		return listOf(actions).stream().map(Enum::name).toList();
	}

	private static String limited(String text, int max) {
		return text.length() > max ? text.substring(0, max) : text;
	}

	private static <T> T require(@Nullable T value, String field) {
		if (value == null) {
			throw InvalidRequestException.invalidField(field, "is required for this dispute type");
		}
		return value;
	}

	private static ConflictException noProposal(Dispute dispute) {
		return new ConflictException(ErrorCodes.DISPUTE_STATUS_CONFLICT, "No proposal is waiting for approval.",
				Map.of(STATUS, dispute.getStatus().name()));
	}

	private static ConflictException disputeOpen() {
		return new ConflictException(ErrorCodes.DISPUTE_OPEN, "A dispute about this is already open.");
	}

	private static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.DISPUTE_NOT_FOUND, "Dispute not found.");
	}

}

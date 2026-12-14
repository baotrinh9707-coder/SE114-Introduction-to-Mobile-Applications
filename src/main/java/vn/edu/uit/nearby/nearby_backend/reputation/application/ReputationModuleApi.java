package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.ProfileReputation;
import vn.edu.uit.nearby.nearby_backend.identity.ReputationSummary;
import vn.edu.uit.nearby.nearby_backend.reputation.CurrentReputation;
import vn.edu.uit.nearby.nearby_backend.reputation.ModeratedReview;
import vn.edu.uit.nearby.nearby_backend.reputation.ModerationPenalties;
import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;
import vn.edu.uit.nearby.nearby_backend.reputation.ReputationLookup;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewHidden;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewModeration;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Penalty;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.PenaltySource;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationHold;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewTag;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TriggerType;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.UserTradeStats;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.PenaltyRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReputationHoldRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.UserTradeStatsRepository;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.event.EventIds;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;

/**
 * The reputation module's answers to other modules: the facades Moderation calls
 * (registers RP-W1..W4, MD-W1), the lookup, and the identity SPI behind the profile trust
 * panel (register ID-W2). Every method joins the caller's database transaction.
 */
@Service
@Transactional
public class ReputationModuleApi implements ReviewModeration, ModerationPenalties, ReputationLookup, ProfileReputation {

	private static final int DISPLAY_SCALE = 1;

	private final ReviewRepository reviews;

	private final PenaltyRepository penalties;

	private final ReputationHoldRepository holds;

	private final UserTradeStatsRepository stats;

	private final ReputationRecomputer recomputer;

	private final TransactionLookup transactions;

	private final ReputationParameters parameters;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	ReputationModuleApi(ReviewRepository reviews, PenaltyRepository penalties, ReputationHoldRepository holds,
			UserTradeStatsRepository stats, ReputationRecomputer recomputer, TransactionLookup transactions,
			ReputationParameters parameters, ApplicationEventPublisher events, Clock clock) {
		this.reviews = reviews;
		this.penalties = penalties;
		this.holds = holds;
		this.stats = stats;
		this.recomputer = recomputer;
		this.transactions = transactions;
		this.parameters = parameters;
		this.events = events;
		this.clock = clock;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<ModeratedReview> find(UUID reviewId) {
		return reviews.findById(reviewId)
			.map(review -> new ModeratedReview(review.getId(), review.getTransactionId(), review.getReviewerId(),
					review.getRevieweeId(), review.getStars(), review.getComment(),
					review.sortedTags().stream().map(ReviewTag::getCode).toList(), review.getStatus().name(),
					review.getCreatedAt(), review.getPublishedAt()));
	}

	@Override
	public void hide(UUID reviewId, UUID moderatorId, String reason) {
		Review review = reviews.findLockedById(reviewId)
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.REVIEW_NOT_FOUND, "No such review."));
		Instant now = clock.instant();
		if (review.hide(reason, now)) {
			reviews.save(review);
			events.publishEvent(new ReviewHidden(review.getId(), review.getTransactionId(), review.getReviewerId(),
					review.getRevieweeId(), moderatorId, review.getHiddenReason(), now));
		}
	}

	@Override
	public void applyReportPenalty(UUID reportId, UUID userId) {
		Instant now = clock.instant();
		recomputer.lockUser(userId, now);
		if (penalties.findByKindAndSourceId(PenaltyKind.REPORT, reportId).isEmpty()) {
			penalties.save(Penalty.confirmed(new PenaltySource(userId, PenaltyKind.REPORT, reportId, null, now), now));
		}
		recomputer.recompute(userId, TriggerType.EVENT, EventIds.of("ReportUpheld", reportId), now);
	}

	@Override
	public void reverseReportPenalty(UUID reportId, String reason) {
		penalties.findByKindAndSourceId(PenaltyKind.REPORT, reportId)
			.ifPresent(penalty -> reverseAndRecompute(penalty, reason, EventIds.of("ReportReversed", reportId)));
	}

	@Override
	public void freeze(UUID disputeId, UUID transactionId) {
		if (holds.existsById(disputeId)) {
			return;
		}
		holds.save(new ReputationHold(disputeId, transactionId, clock.instant()));
		recomputeParties(transactionId, EventIds.of("DisputeFrozen", disputeId));
	}

	@Override
	public void unfreeze(UUID disputeId, UUID transactionId) {
		holds.findById(disputeId).filter(hold -> hold.release(clock.instant())).ifPresent(hold -> {
			holds.save(hold);
			recomputeParties(hold.getTransactionId(), EventIds.of("DisputeReleased", disputeId));
		});
	}

	@Override
	public void reverse(UUID transactionId, PenaltyKind kind) {
		if (kind == PenaltyKind.REPORT) {
			throw new IllegalArgumentException("A report penalty is reversed by reverseReportPenalty");
		}
		for (Penalty penalty : penalties.findByTransactionIdAndKind(transactionId, kind)) {
			reverseAndRecompute(penalty, "DISPUTE_UPHELD", EventIds.of("PenaltyReversed", penalty.getId()));
		}
	}

	@Override
	@Transactional(readOnly = true)
	public CurrentReputation current(UUID userId) {
		ReputationSummary summary = reputationOf(userId);
		return new CurrentReputation(userId, summary.score(), summary.tier(), summary.reviewCount(),
				summary.completedCount());
	}

	/**
	 * ID-W2 (FR-ID-12, FR-ID-13): the copy in {@code user_trade_stats}, 50 / NEW before
	 * the first event (plan D10); the counts are live.
	 */
	@Override
	@Transactional(readOnly = true)
	public ReputationSummary reputationOf(UUID userId) {
		Optional<UserTradeStats> copy = stats.findById(userId);
		BigDecimal score = copy.map(UserTradeStats::getCurrentScore).orElseGet(parameters::baselineScore);
		String tier = copy.map(found -> found.getCurrentTier().name()).orElse("NEW");
		return new ReputationSummary(score.setScale(DISPLAY_SCALE, RoundingMode.HALF_UP), tier,
				reviews.countPublishedAbout(userId), transactions.completedCount(userId),
				copy.map(UserTradeStats::getResponseRate).orElse(null));
	}

	private void reverseAndRecompute(Penalty penalty, String reason, UUID eventId) {
		Instant now = clock.instant();
		recomputer.lockUser(penalty.getUserId(), now);
		Penalty locked = penalties.findLockedById(penalty.getId()).orElseThrow();
		if (locked.reverse(reason, now)) {
			penalties.save(locked);
			recomputer.recompute(locked.getUserId(), TriggerType.EVENT, eventId, now);
		}
	}

	private void recomputeParties(UUID transactionId, UUID eventId) {
		Instant now = clock.instant();
		Set<UUID> users = new LinkedHashSet<>();
		transactions.find(transactionId).ifPresent(transaction -> {
			users.add(transaction.buyerId());
			users.add(transaction.sellerId());
		});
		penalties.findByTransactionId(transactionId).forEach(penalty -> users.add(penalty.getUserId()));
		users.stream().sorted().forEach(userId -> recomputer.recompute(userId, TriggerType.EVENT, eventId, now));
	}

}

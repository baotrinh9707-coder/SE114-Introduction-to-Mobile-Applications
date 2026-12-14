package vn.edu.uit.nearby.nearby_backend.reputation.application;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.listing.SellerScores;
import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;
import vn.edu.uit.nearby.nearby_backend.reputation.ReputationUpdated;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.CompletedTrades;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.PenaltyCounts;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationCalculator;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationResult;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationSnapshot;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TriggerType;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.UserTradeStats;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.WeightedReview;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.PenaltyRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReputationSnapshotRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.ReviewRepository;
import vn.edu.uit.nearby.nearby_backend.reputation.infrastructure.UserTradeStatsRepository;
import vn.edu.uit.nearby.nearby_backend.transaction.CompletedCounts;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionLookup;

/**
 * UC-SY-01 (FR-RP-07..09): recomputes one user's score from the stored inputs, writes a
 * snapshot, copies it to {@code user_trade_stats} and listing ({@code SellerScores},
 * DEC-LS-2) and publishes {@code ReputationUpdated}.
 *
 * <p>
 * Idempotent: an event snapshot carries the event's name-based id and a replay writes
 * nothing (plan D8); a nightly run writes only when a visible value changed. The user's
 * stats row is locked first, so the recomputations of one user are serialised (S13).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ReputationRecomputer {

	private final UserTradeStatsRepository stats;

	private final ReputationSnapshotRepository snapshots;

	private final ReviewRepository reviews;

	private final PenaltyRepository penalties;

	private final TransactionLookup transactions;

	private final SellerScores sellerScores;

	private final ReputationParameters parameters;

	private final ApplicationEventPublisher events;

	ReputationRecomputer(UserTradeStatsRepository stats, ReputationSnapshotRepository snapshots,
			ReviewRepository reviews, PenaltyRepository penalties, TransactionLookup transactions,
			SellerScores sellerScores, ReputationParameters parameters, ApplicationEventPublisher events) {
		this.stats = stats;
		this.snapshots = snapshots;
		this.reviews = reviews;
		this.penalties = penalties;
		this.transactions = transactions;
		this.sellerScores = sellerScores;
		this.parameters = parameters;
		this.events = events;
	}

	/**
	 * Locks the user's stats row, creating the 50 / NEW baseline first when it is missing
	 * (plan D10).
	 */
	public UserTradeStats lockUser(UUID userId, Instant now) {
		stats.insertBaselineIfAbsent(userId, parameters.baselineScore(), now);
		return stats.findLockedByUserId(userId).orElseThrow();
	}

	/**
	 * @param triggerEventId the event's id; null for a nightly or manual run
	 * @return the new result, or empty when nothing was written
	 */
	public Optional<ReputationResult> recompute(UUID userId, TriggerType trigger, @Nullable UUID triggerEventId,
			Instant now) {
		UserTradeStats userStats = lockUser(userId, now);
		if (triggerEventId != null && snapshots.existsByUserIdAndTriggerEventId(userId, triggerEventId)) {
			return Optional.empty();
		}
		CompletedTrades trades = completedTradesOf(userId);
		ReputationResult result = ReputationCalculator.compute(countedReviewsAbout(userId), penaltiesOf(userId),
				trades.total(), now, parameters.rules());
		Optional<ReputationResult> previous = snapshots.findFirstByUserIdOrderByComputedAtDescIdDesc(userId)
			.map(ReputationSnapshot::toResult);
		if (trigger == TriggerType.NIGHTLY) {
			userStats.markNightlyRun(now);
			if (previous.filter(result::hasSameOutcomeAs).isPresent()) {
				return Optional.empty();
			}
		}
		snapshots.save(new ReputationSnapshot(userId, result, trigger, triggerEventId, now));
		userStats.copy(result, trades, now);
		if (previous.filter(before -> before.score().compareTo(result.score()) == 0 && before.tier() == result.tier())
			.isEmpty()) {
			sellerScores.update(userId, result.score(), result.tier().name());
		}
		events.publishEvent(new ReputationUpdated(userId, result.score(), result.tier().name(), trigger.name(), now));
		return Optional.of(result);
	}

	private List<WeightedReview> countedReviewsAbout(UUID userId) {
		return reviews.findCountedReviewsAbout(userId)
			.stream()
			.map(review -> new WeightedReview(review.starRating(), review.getCFactor(), review.getPublishedAt()))
			.toList();
	}

	private PenaltyCounts penaltiesOf(UUID userId) {
		Map<PenaltyKind, Long> byKind = new EnumMap<>(PenaltyKind.class);
		penalties.countCountedByKind(userId).forEach(count -> byKind.put(count.getKind(), count.getCount()));
		return new PenaltyCounts(count(byKind, PenaltyKind.REPORT), count(byKind, PenaltyKind.NO_SHOW),
				count(byKind, PenaltyKind.LATE_CANCEL));
	}

	private CompletedTrades completedTradesOf(UUID userId) {
		CompletedCounts counts = transactions.completedCounts(userId);
		return new CompletedTrades(Math.toIntExact(counts.asBuyer()), Math.toIntExact(counts.asSeller()));
	}

	private static int count(Map<PenaltyKind, Long> byKind, PenaltyKind kind) {
		return Math.toIntExact(byKind.getOrDefault(kind, 0L));
	}

}

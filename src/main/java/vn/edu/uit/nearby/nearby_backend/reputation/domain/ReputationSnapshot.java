package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One computation of a user's score (FR-RP-09, {@code reputation_snapshots}); the latest
 * row is the current score. It keeps Σw, Σwr, S and P so the score can be reproduced
 * (appendix D "Tính chất"). Rows are never changed.
 */
@Getter
@Entity
@Table(name = "reputation_snapshots")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReputationSnapshot {

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Column(nullable = false, updatable = false)
	private BigDecimal score;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false)
	private ReputationTier tier;

	@Column(name = "bayes_s", nullable = false, updatable = false)
	private BigDecimal bayesS;

	@Column(name = "weight_sum", nullable = false, updatable = false)
	private BigDecimal weightSum;

	@Column(name = "weighted_rating_sum", nullable = false, updatable = false)
	private BigDecimal weightedRatingSum;

	@Column(name = "published_review_count", nullable = false, updatable = false)
	private int publishedReviewCount;

	@Column(name = "completed_trade_count", nullable = false, updatable = false)
	private int completedTradeCount;

	@Column(nullable = false, updatable = false)
	private BigDecimal penalty;

	@Column(name = "upheld_report_count", nullable = false, updatable = false)
	private int upheldReportCount;

	@Column(name = "noshow_count", nullable = false, updatable = false)
	private int noshowCount;

	@Column(name = "late_cancel_count", nullable = false, updatable = false)
	private int lateCancelCount;

	@Enumerated(EnumType.STRING)
	@Column(name = "trigger_type", nullable = false, updatable = false)
	private TriggerType triggerType;

	@Column(name = "trigger_event_id", updatable = false)
	private @Nullable UUID triggerEventId;

	@Column(name = "computed_at", nullable = false, updatable = false)
	private Instant computedAt;

	public ReputationSnapshot(UUID userId, ReputationResult result, TriggerType triggerType,
			@Nullable UUID triggerEventId, Instant computedAt) {
		this.id = UUID.randomUUID();
		this.userId = userId;
		this.score = result.score();
		this.tier = result.tier();
		this.bayesS = result.bayesS();
		this.weightSum = result.weightSum();
		this.weightedRatingSum = result.weightedRatingSum();
		this.publishedReviewCount = result.publishedReviewCount();
		this.completedTradeCount = result.completedTradeCount();
		this.penalty = result.penalty();
		this.upheldReportCount = result.penalties().upheldReports();
		this.noshowCount = result.penalties().noShows();
		this.lateCancelCount = result.penalties().lateCancels();
		this.triggerType = triggerType;
		this.triggerEventId = triggerEventId;
		this.computedAt = computedAt.truncatedTo(ChronoUnit.MILLIS);
	}

	/**
	 * The stored values as a result, to compare a new computation with (plan D8).
	 */
	public ReputationResult toResult() {
		return new ReputationResult(bayesS, weightSum, weightedRatingSum, penalty, score, tier, publishedReviewCount,
				completedTradeCount, new PenaltyCounts(upheldReportCount, noshowCount, lateCancelCount));
	}

}

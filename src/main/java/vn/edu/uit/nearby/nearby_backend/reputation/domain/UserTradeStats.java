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
import jakarta.persistence.Version;

import org.jspecify.annotations.Nullable;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * The per-user copy of the current score, tier and counters ({@code user_trade_stats}).
 * The row is also the lock that serialises the recomputations of one user (reading S13).
 * {@code response_rate} is written only by {@code ResponseRateJob} (UC-SY-17) and mapped
 * read-only here; median response and retrade rate stay null (R2, RP-W5).
 */
@Getter
@Entity
@Table(name = "user_trade_stats")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserTradeStats {

	@Id
	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "current_score", nullable = false)
	private BigDecimal currentScore;

	@Enumerated(EnumType.STRING)
	@Column(name = "current_tier", nullable = false)
	private ReputationTier currentTier;

	@Column(name = "completed_count", nullable = false)
	private int completedCount;

	@Column(name = "completed_as_seller", nullable = false)
	private int completedAsSeller;

	@Column(name = "completed_as_buyer", nullable = false)
	private int completedAsBuyer;

	@Column(name = "upheld_report_count", nullable = false)
	private int upheldReportCount;

	@Column(name = "noshow_count", nullable = false)
	private int noshowCount;

	@Column(name = "late_cancel_count", nullable = false)
	private int lateCancelCount;

	@Column(name = "response_rate", insertable = false, updatable = false)
	private @Nullable BigDecimal responseRate;

	@Column(name = "computed_at")
	private @Nullable Instant computedAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	/**
	 * FR-RP-01: 50 / NEW.
	 */
	public static UserTradeStats baseline(UUID userId, BigDecimal baselineScore, Instant now) {
		UserTradeStats stats = new UserTradeStats();
		stats.userId = userId;
		stats.currentScore = baselineScore;
		stats.currentTier = ReputationTier.NEW;
		stats.updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
		return stats;
	}

	public void copy(ReputationResult result, CompletedTrades trades, Instant now) {
		currentScore = result.score();
		currentTier = result.tier();
		completedAsBuyer = trades.asBuyer();
		completedAsSeller = trades.asSeller();
		completedCount = trades.total();
		upheldReportCount = result.penalties().upheldReports();
		noshowCount = result.penalties().noShows();
		lateCancelCount = result.penalties().lateCancels();
		updatedAt = now.truncatedTo(ChronoUnit.MILLIS);
	}

	public void markNightlyRun(Instant now) {
		computedAt = now.truncatedTo(ChronoUnit.MILLIS);
	}

}

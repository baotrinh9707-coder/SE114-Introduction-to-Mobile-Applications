package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.RateLimitExceededException;

/**
 * FR-MD-01 limits (plan R1): at most {@code report.max_per_day} reports per reporter in
 * any rolling 24 hours, and one report per (reporter, target) inside
 * {@code report.duplicate_window_hours}, whatever its status. A report made exactly one
 * window ago no longer counts.
 */
public record ReportQuota(int maxPerDay, Duration duplicateWindow) {

	public static final Duration DAILY_WINDOW = Duration.ofHours(24);

	/**
	 * Reports created after this instant count toward the daily limit.
	 */
	public Instant dailyWindowStart(Instant now) {
		return now.minus(DAILY_WINDOW);
	}

	/**
	 * A report of the same target created after this instant is a duplicate.
	 */
	public Instant duplicateWindowStart(Instant now) {
		return now.minus(duplicateWindow);
	}

	/**
	 * @param latestOnSameTarget the reporter's latest report of the same target
	 * @throws ConflictException 409 {@code REPORT_DUPLICATE} (UC-SP-01 E1)
	 */
	public void requireNotDuplicate(Optional<Instant> latestOnSameTarget, Instant now) {
		Instant windowStart = duplicateWindowStart(now);
		if (latestOnSameTarget.filter(reportedAt -> reportedAt.isAfter(windowStart)).isPresent()) {
			throw new ConflictException(ErrorCodes.REPORT_DUPLICATE,
					"You already reported this within the last " + duplicateWindow.toHours() + " hours.",
					Map.of("reportedAt", latestOnSameTarget.get().toString()));
		}
	}

	/**
	 * @param recentReports when the reporter's earlier reports were created; older ones
	 * are ignored
	 * @throws RateLimitExceededException 429 {@code RATE_LIMITED} with
	 * {@code Retry-After} until the oldest counted report leaves the window (UC-SP-01 E2)
	 */
	public void requireWithinDailyLimit(List<Instant> recentReports, Instant now) {
		Instant windowStart = dailyWindowStart(now);
		List<Instant> counted = recentReports.stream().filter(at -> at.isAfter(windowStart)).sorted().toList();
		if (counted.size() >= maxPerDay) {
			Duration retryAfter = Duration.between(now, counted.getFirst().plus(DAILY_WINDOW));
			throw new RateLimitExceededException(ErrorCodes.RATE_LIMITED,
					"At most " + maxPerDay + " reports per 24 hours.", retryAfter);
		}
	}

}

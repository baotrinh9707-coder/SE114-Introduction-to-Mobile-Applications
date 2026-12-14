package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.NOW;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.RateLimitExceededException;

@DisplayName("ReportQuota: FR-MD-01 report.max_per_day = 10, report.duplicate_window_hours = 24 (plan R1)")
class ReportQuotaTests {

	private final ReportQuota quota = new ReportQuota(10, Duration.ofHours(24));

	@Test
	@DisplayName("the 10th report in 24 h is accepted")
	void tenthIsAccepted() {
		assertThatCode(() -> quota.requireWithinDailyLimit(earlierReports(9), NOW)).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("the 11th report in 24 h is 429 RATE_LIMITED with Retry-After until the oldest leaves the window")
	void eleventhIsRateLimited() {
		List<Instant> earlier = earlierReports(10);

		assertThatThrownBy(() -> quota.requireWithinDailyLimit(earlier, NOW))
			.isInstanceOfSatisfying(RateLimitExceededException.class, error -> {
				assertThat(error).hasFieldOrPropertyWithValue("code", "RATE_LIMITED");
				assertThat(error.getRetryAfter()).contains(Duration.ofHours(14));
			});
	}

	@Test
	@DisplayName("the window is rolling: a report made exactly 24 h ago no longer counts")
	void rollingWindow() {
		List<Instant> earlier = new java.util.ArrayList<>(earlierReports(9));
		earlier.add(NOW.minus(Duration.ofHours(24)));

		assertThatCode(() -> quota.requireWithinDailyLimit(earlier, NOW)).doesNotThrowAnyException();
		assertThat(quota.dailyWindowStart(NOW)).isEqualTo(NOW.minus(Duration.ofHours(24)));
	}

	@Test
	@DisplayName("the same target reported 23:59:59 ago is 409 REPORT_DUPLICATE (UC-SP-01 E1)")
	void duplicateJustInsideTheWindow() {
		Optional<Instant> latest = Optional.of(NOW.minus(Duration.ofHours(24)).plusSeconds(1));

		assertThatThrownBy(() -> quota.requireNotDuplicate(latest, NOW)).isInstanceOf(ConflictException.class)
			.hasFieldOrPropertyWithValue("code", "REPORT_DUPLICATE");
	}

	@Test
	@DisplayName("the same target reported exactly 24:00:00 ago, or never, is accepted")
	void duplicateWindowEnds() {
		assertThatCode(() -> quota.requireNotDuplicate(Optional.of(NOW.minus(Duration.ofHours(24))), NOW))
			.doesNotThrowAnyException();
		assertThatCode(() -> quota.requireNotDuplicate(Optional.empty(), NOW)).doesNotThrowAnyException();
		assertThat(quota.duplicateWindowStart(NOW)).isEqualTo(NOW.minus(Duration.ofHours(24)));
	}

	@Test
	@DisplayName("no earlier report: accepted")
	void firstReport() {
		assertThatCode(() -> quota.requireWithinDailyLimit(List.of(), NOW)).doesNotThrowAnyException();
	}

	private static List<Instant> earlierReports(int count) {
		return IntStream.range(0, count).mapToObj(hour -> NOW.minus(Duration.ofHours(10 - hour))).toList();
	}

}

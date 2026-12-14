package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.SRS_RULES;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.fiveStars;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.fiveStarsToday;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ReputationCalculatorTests {

	/**
	 * Every row of SRS appendix D {@code tab:rep-example}: Σw, Σwr, S, P, displayed R,
	 * tier; plus the stored R (reading S6, scale 2 HALF_UP).
	 */
	static Stream<Arguments> appendixDExample() {
		return Stream.of(
				Arguments.of(1, "new user, no review", List.of(), PenaltyCounts.NONE, 0, "0.0000", "0.0000", "0.50000",
						"0.00", "50.00", "50.0", ReputationTier.NEW),
				Arguments.of(2, "one 5-star review today", fiveStarsToday(1), PenaltyCounts.NONE, 1, "1.0000", "1.0000",
						"0.62500", "0.00", "62.50", "62.5", ReputationTier.NEW),
				Arguments.of(3, "three 5-star reviews today", fiveStarsToday(3), PenaltyCounts.NONE, 3, "3.0000",
						"3.0000", "0.75000", "0.00", "75.00", "75.0", ReputationTier.TRUSTED),
				Arguments.of(4, "ten 5-star reviews today, 10 trades", fiveStarsToday(10), PenaltyCounts.NONE, 10,
						"10.0000", "10.0000", "0.88462", "0.00", "88.46", "88.5", ReputationTier.HIGHLY_TRUSTED),
				Arguments.of(5, "ten 5-star reviews, 90 days old", fiveStars(10, Duration.ofDays(90)),
						PenaltyCounts.NONE, 10, "5.0000", "5.0000", "0.81250", "0.00", "81.25", "81.3",
						ReputationTier.TRUSTED),
				Arguments.of(6, "one 5-star review of an auto-confirmed trade (c = 0.8)",
						List.of(WeightedReview.of(5, new BigDecimal("0.800"), NOW)), PenaltyCounts.NONE, 1, "0.8000",
						"0.8000", "0.60526", "0.00", "60.53", "60.5", ReputationTier.NEW),
				Arguments.of(7, "two reviews today: 5 and 2 stars",
						List.of(WeightedReview.of(5, BigDecimal.ONE, NOW), WeightedReview.of(2, BigDecimal.ONE, NOW)),
						PenaltyCounts.NONE, 2, "2.0000", "1.2500", "0.55000", "0.00", "55.00", "55.0",
						ReputationTier.NEW),
				Arguments.of(8, "case 3 + one upheld report", fiveStarsToday(3), new PenaltyCounts(1, 0, 0), 3,
						"3.0000", "3.0000", "0.75000", "5.00", "70.00", "70.0", ReputationTier.TRUSTED),
				Arguments.of(9, "case 3 + one report and one no-show", fiveStarsToday(3), new PenaltyCounts(1, 1, 0), 3,
						"3.0000", "3.0000", "0.75000", "7.00", "68.00", "68.0", ReputationTier.STANDARD));
	}

	@ParameterizedTest(name = "FR-RP-07 appendix D row {0}: {1}")
	@MethodSource("appendixDExample")
	void reproducesTheAppendixDExample(int row, String description, List<WeightedReview> reviews,
			PenaltyCounts penalties, int completedTrades, String weightSum, String weightedRatingSum, String s,
			String p, String storedScore, String shownScore, ReputationTier tier) {
		ReputationResult result = ReputationCalculator.compute(reviews, penalties, completedTrades, NOW, SRS_RULES);

		assertThat(result.weightSum()).isEqualByComparingTo(weightSum);
		assertThat(result.weightedRatingSum()).isEqualByComparingTo(weightedRatingSum);
		assertThat(result.bayesS()).isEqualByComparingTo(s);
		assertThat(result.penalty()).isEqualByComparingTo(p);
		assertThat(result.score()).isEqualTo(new BigDecimal(storedScore));
		assertThat(result.displayScore()).isEqualTo(new BigDecimal(shownScore));
		assertThat(result.tier()).isEqualTo(tier);
	}

	@Test
	@DisplayName("FR-RP-07: a penalty larger than 100·S clamps R to 0, never below")
	void clampsAtZero() {
		ReputationResult result = ReputationCalculator.compute(List.of(), new PenaltyCounts(20, 5, 5), 0, NOW,
				SRS_RULES);

		assertThat(result.score()).isEqualByComparingTo("0.00");
		assertThat(result.penalty()).isEqualByComparingTo("120.00");
	}

	@Test
	@DisplayName("FR-RP-07: R never exceeds 100")
	void neverAboveOneHundred() {
		ReputationResult result = ReputationCalculator.compute(fiveStarsToday(1000), PenaltyCounts.NONE, 1000, NOW,
				SRS_RULES);

		assertThat(result.score()).isLessThanOrEqualTo(new BigDecimal("100.00"));
		assertThat(result.tier()).isEqualTo(ReputationTier.HIGHLY_TRUSTED);
	}

	@Test
	@DisplayName("FR-RP-09, ADR-06: the same inputs at the same instant give the same result")
	void isDeterministic() {
		List<WeightedReview> reviews = fiveStars(4, Duration.ofDays(17));

		assertThat(ReputationCalculator.compute(reviews, new PenaltyCounts(0, 1, 1), 4, NOW, SRS_RULES))
			.isEqualTo(ReputationCalculator.compute(reviews, new PenaltyCounts(0, 1, 1), 4, NOW, SRS_RULES));
	}

	@Test
	@DisplayName("FR-RP-06: an older review weighs less, so the score drifts towards the prior")
	void decayMovesTowardsThePrior() {
		List<WeightedReview> reviews = fiveStarsToday(3);

		ReputationResult today = ReputationCalculator.compute(reviews, PenaltyCounts.NONE, 3, NOW, SRS_RULES);
		ReputationResult later = ReputationCalculator.compute(reviews, PenaltyCounts.NONE, 3,
				NOW.plus(Duration.ofDays(180)), SRS_RULES);

		assertThat(later.score()).isLessThan(today.score()).isGreaterThan(new BigDecimal("50"));
		assertThat(later.weightSum()).isEqualByComparingTo("0.7500");
	}

	@Test
	void hasSameOutcomeComparesTheVisibleValues() {
		ReputationResult a = ReputationCalculator.compute(fiveStarsToday(3), PenaltyCounts.NONE, 3, NOW, SRS_RULES);
		ReputationResult b = ReputationCalculator.compute(fiveStarsToday(3), PenaltyCounts.NONE, 4, NOW, SRS_RULES);

		assertThat(a.hasSameOutcomeAs(a)).isTrue();
		assertThat(a.hasSameOutcomeAs(b)).isFalse();
	}

}

package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.SRS_C_FACTORS;

import java.math.BigDecimal;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReviewWeightTests {

	private static final Duration HALF_LIFE = Duration.ofDays(90);

	@ParameterizedTest(name = "FR-RP-06: {0} days old, c = 1 -> w = {1}")
	@CsvSource({ "0, 1.0", "90, 0.5", "180, 0.25", "45, 0.70710678" })
	void halvesEveryHalfLife(int ageDays, double expected) {
		assertThat(ReviewWeight.of(NOW.minus(Duration.ofDays(ageDays)), NOW, HALF_LIFE, BigDecimal.ONE))
			.isCloseTo(expected, within(1e-8));
	}

	@Test
	@DisplayName("FR-RP-06: a review of an auto-confirmed trade weighs 0.8 on its publication day")
	void autoConfirmedOnPublicationDay() {
		BigDecimal c = SRS_C_FACTORS.factorFor(false, true, false);

		assertThat(ReviewWeight.of(NOW, NOW, HALF_LIFE, c)).isCloseTo(0.8, within(1e-12));
	}

	@Test
	void aPublicationAfterTheInstantCountsAsAgeZero() {
		assertThat(ReviewWeight.of(NOW.plusSeconds(60), NOW, HALF_LIFE, BigDecimal.ONE)).isEqualTo(1.0);
	}

	@ParameterizedTest(name = "FR-RP-06 c factor: gps={0}, auto={1}, same pair={2} -> {3}")
	@CsvSource({ "false, false, false, 1.000", "false, true, false, 0.800", "false, false, true, 0.500",
			"false, true, true, 0.400", "true, false, false, 1.200", "true, true, true, 0.480" })
	void cFactorMultipliesTheApplicableFactors(boolean gps, boolean auto, boolean samePair, String expected) {
		assertThat(SRS_C_FACTORS.factorFor(gps, auto, samePair)).isEqualTo(new BigDecimal(expected));
	}

}

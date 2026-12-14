package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReputationTierTests {

	@ParameterizedTest(name = "FR-RP-08 boundary: R = {0}, {1} reviews, {2} trades -> {3}")
	@CsvSource({ "39.90, 5, 20, CAUTION", "39.99, 5, 20, CAUTION", "40.00, 5, 20, STANDARD", "69.90, 5, 20, STANDARD",
			"69.99, 5, 20, STANDARD", "70.00, 5, 20, TRUSTED", "84.90, 5, 20, TRUSTED", "84.99, 5, 20, TRUSTED",
			"85.00, 5, 20, HIGHLY_TRUSTED", "90.00, 5, 9, TRUSTED", "90.00, 5, 10, HIGHLY_TRUSTED", "90.00, 2, 10, NEW",
			"10.00, 2, 0, NEW", "90.00, 3, 10, HIGHLY_TRUSTED", "0.00, 3, 0, CAUTION" })
	void tierFollowsTheThresholds(String score, int reviews, int trades, ReputationTier expected) {
		assertThat(ReputationTier.of(new BigDecimal(score), reviews, trades, TierThresholds.SRS_DEFAULTS))
			.isEqualTo(expected);
	}

}

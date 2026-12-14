package vn.edu.uit.nearby.nearby_backend.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.CFactorRules;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationRules;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.TierThresholds;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * V19 seeds every reputation key of {@code tab:params} with its SRS value and renames the
 * two stale V8 keys (OI-06); V19 also seeds the nine tags of the dictionary.
 */
@IntegrationTest
class ReputationParametersIntegrationTests {

	@Autowired
	ReputationParameters parameters;

	@Autowired
	JdbcClient jdbc;

	@Test
	@DisplayName("tab:params: review window 14 d, publish delay 3 d, dispute window 7 d")
	void reviewTimings() {
		assertThat(parameters.reviewTimings().window()).isEqualTo(Duration.ofDays(14));
		assertThat(parameters.reviewTimings().publishDelay()).isEqualTo(Duration.ofDays(3));
		assertThat(parameters.disputeWindow()).isEqualTo(Duration.ofDays(7));
	}

	@Test
	@DisplayName("tab:params: baseline 50, C 3, half-life 90 d, penalties 5 / 2, tiers 40 / 70 / 85, 10 trades, 3 reviews")
	void rules() {
		ReputationRules rules = parameters.rules();

		assertThat(rules.baselineScore()).isEqualByComparingTo("50");
		assertThat(parameters.baselineScore()).isEqualTo(new BigDecimal("50.00"));
		assertThat(rules.priorWeight()).isEqualTo(3.0);
		assertThat(rules.halfLife()).isEqualTo(Duration.ofDays(90));
		assertThat(rules.penaltyReport()).isEqualTo(5);
		assertThat(rules.penaltyNoShow()).isEqualTo(2);
		assertThat(rules.tiers()).usingRecursiveComparison()
			.withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
			.isEqualTo(TierThresholds.SRS_DEFAULTS);
	}

	@Test
	@DisplayName("OI-06: c factors under the tab:params key names: GPS 1.2, auto 0.8, same pair 0.5 in 30 d")
	void cFactors() {
		CFactorRules rules = parameters.cFactorRules();

		assertThat(rules.gpsConfirmed()).isEqualByComparingTo("1.2");
		assertThat(rules.autoConfirmed()).isEqualByComparingTo("0.8");
		assertThat(rules.samePair()).isEqualByComparingTo("0.5");
		assertThat(rules.samePairWindow()).isEqualTo(Duration.ofDays(30));
		assertThat(jdbc
			.sql("SELECT count(*) FROM app_parameters WHERE key IN "
					+ "('reputation.gps_confirmed_weight', 'reputation.same_pair_weight')")
			.query(Long.class)
			.single()).isZero();
	}

	@Test
	@DisplayName("reading S3: nine tags, five positive and four negative, three for sellers only")
	void tagSeed() {
		assertThat(jdbc.sql("SELECT polarity, count(*) FROM review_tags GROUP BY polarity ORDER BY polarity")
			.query((rs, row) -> rs.getString(1) + "=" + rs.getInt(2))
			.list()).containsExactly("NEGATIVE=4", "POSITIVE=5");
		assertThat(jdbc.sql("SELECT code FROM review_tags WHERE applies_to = 'SELLER' ORDER BY sort_order")
			.query(String.class)
			.list()).containsExactly("AS_DESCRIBED", "FAIR_PRICE", "NOT_AS_DESCRIBED");
		assertThat(jdbc.sql("SELECT label FROM review_tags WHERE code = 'PUNCTUAL'").query(String.class).single())
			.isEqualTo("Đúng giờ");
	}

}

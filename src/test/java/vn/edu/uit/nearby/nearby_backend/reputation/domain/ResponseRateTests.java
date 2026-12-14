package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ResponseRateTests {

	@ParameterizedTest(name = "{1}/{0} → {2}")
	@CsvSource({ "1, 1, 1.0000", "2, 1, 0.5000", "3, 2, 0.6667", "3, 1, 0.3333", "6, 0, 0.0000", "8, 7, 0.8750" })
	@DisplayName("FR-RP-10: answered / received with four decimals, half up (numeric(5,4))")
	void rate(int received, int answered, String expected) {
		assertThat(ResponseRate.of(received, answered))
			.hasValueSatisfying(rate -> assertThat(rate).isEqualByComparingTo(expected).hasScaleOf(4));
	}

	@Test
	@DisplayName("FR-RP-10 exception: no first message in the window means no rate (\"—\")")
	void noData() {
		assertThat(ResponseRate.of(0, 0)).isEmpty();
	}

	@Test
	@DisplayName("impossible counts are refused")
	void refusesNonsense() {
		assertThatThrownBy(() -> ResponseRate.of(1, 2)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ResponseRate.of(-1, 0)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("reading S22: 30 days that end 24 hours before the run")
	void window() {
		Instant now = Instant.parse("2026-12-05T20:30:00Z");

		assertThat(ResponseRate.windowEnd(now)).isEqualTo("2026-12-04T20:30:00Z");
		assertThat(ResponseRate.windowStart(now)).isEqualTo("2026-11-04T20:30:00Z");
	}

}

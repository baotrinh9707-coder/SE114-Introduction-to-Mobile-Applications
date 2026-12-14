package vn.edu.uit.nearby.nearby_backend.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CursorInstantTests {

	@Test
	@DisplayName("Keeps microseconds, the precision of timestamptz, so keyset pages skip no row")
	void keepsMicroseconds() {
		Instant stored = Instant.parse("2026-12-06T08:39:51.123456Z");

		assertThat(CursorInstant.parse(CursorInstant.format(stored))).isEqualTo(stored);
	}

	@Test
	@DisplayName("Two rows in one millisecond get different cursor times")
	void separatesRowsInOneMillisecond() {
		Instant earlier = Instant.parse("2026-12-06T08:39:51.123100Z");
		Instant later = Instant.parse("2026-12-06T08:39:51.123900Z");

		assertThat(CursorInstant.format(earlier)).isNotEqualTo(CursorInstant.format(later));
	}

	@Test
	@DisplayName("Nanoseconds from a Linux clock are cut to microseconds")
	void truncatesNanoseconds() {
		Instant fromClock = Instant.parse("2026-12-06T08:39:51.123456789Z");

		assertThat(CursorInstant.parse(CursorInstant.format(fromClock)))
			.isEqualTo(Instant.parse("2026-12-06T08:39:51.123456Z"))
			.isEqualTo(CursorInstant.toStoredPrecision(fromClock));
	}

	@Test
	@DisplayName("A cursor issued before the change, in epoch milliseconds, still decodes")
	void readsLegacyMilliseconds() {
		assertThat(CursorInstant.parse("1760000000123")).isEqualTo(Instant.ofEpochMilli(1_760_000_000_123L));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "abc", "1.23", "1.1234567", "1.-23456", "2026-12-06T08:39:51Z" })
	void rejectsOtherText(String text) {
		assertThatThrownBy(() -> CursorInstant.parse(text)).isInstanceOf(IllegalArgumentException.class);
	}

}

package vn.edu.uit.nearby.nearby_backend.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

class CursorPageTests {

	@Test
	void cursorPreservesSubMillisecondPrecision() {
		Cursor cursor = new Cursor(Instant.parse("2026-11-24T03:00:00.123456Z"), UUID.randomUUID());

		assertThat(Cursor.decode(cursor.encode())).contains(cursor);
		String decodedPayload = new String(Base64.getUrlDecoder().decode(cursor.encode()), StandardCharsets.UTF_8);
		assertThat(decodedPayload).isEqualTo(CursorInstant.format(cursor.createdAt()) + "|" + cursor.id());
	}

	@Test
	void legacyMillisecondCursorStillDecodes() {
		String legacyToken = "MTIzfDEwMDAwMDAwLTAwMDAtNDAwMC04MDAwLTAwMDAwMDAwMDAwMQ";
		UUID id = UUID.fromString("10000000-0000-4000-8000-000000000001");

		assertThat(Cursor.decode(legacyToken)).contains(new Cursor(Instant.ofEpochMilli(123), id));
	}

	@Test
	void legacyV2CursorPreservesItsTimestampAndId() {
		Instant timestamp = Instant.parse("2026-11-24T03:00:00.123456789Z");
		UUID id = UUID.fromString("10000000-0000-4000-8000-000000000001");

		assertThat(Cursor.decode(tokenFor("v2:2026-11-24T03:00:00.123456789Z|" + id)))
			.contains(new Cursor(timestamp, id));
	}

	@ParameterizedTest
	@ValueSource(strings = { "v2:invalid", "9223372036854775807.000000" })
	void invalidTimestampIsRejected(String timestamp) {
		String token = tokenFor(timestamp + "|10000000-0000-4000-8000-000000000001");

		assertThatThrownBy(() -> Cursor.decode(token)).isInstanceOf(InvalidRequestException.class);
	}

	@Test
	void pageDropsTheExtraRowAndPointsNextCursorAtTheLastReturnedItem() {
		List<Cursor> fetched = List.of(cursorAt(3), cursorAt(2), cursorAt(1));

		CursorPage<Cursor> page = CursorPage.of(fetched, 2, cursor -> cursor);

		assertThat(page.items()).containsExactly(fetched.get(0), fetched.get(1));
		assertThat(page.hasMore()).isTrue();
		assertThat(Cursor.decode(page.nextCursor())).contains(fetched.get(1));
	}

	@Test
	void pageWithExactlyLimitRowsIsTheLastPage() {
		CursorPage<Cursor> page = CursorPage.of(List.of(cursorAt(2), cursorAt(1)), 2, cursor -> cursor);

		assertThat(page.hasMore()).isFalse();
		assertThat(page.nextCursor()).isNull();
	}

	@Test
	void emptyResultIsAnEmptyLastPage() {
		CursorPage<Cursor> page = CursorPage.of(List.of(), 20, cursor -> cursor);

		assertThat(page.items()).isEmpty();
		assertThat(page.hasMore()).isFalse();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void missingCursorMeansFirstPage(String token) {
		assertThat(Cursor.decode(token)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "not-a-cursor", "bm8tc2VwYXJhdG9y", "MTIzfG5vdC1hLXV1aWQ" })
	void malformedCursorIsRejected(String token) {
		assertThatThrownBy(() -> Cursor.decode(token)).isInstanceOf(InvalidRequestException.class);
	}

	@ParameterizedTest
	@CsvSource(nullValues = "null", value = { "null,20", "0,20", "-5,20", "1,1", "100,100", "101,100" })
	void limitIsClampedBetweenOneAndMax(Integer requested, int expected) {
		assertThat(CursorPage.clampLimit(requested)).isEqualTo(expected);
	}

	private static Cursor cursorAt(long epochMilli) {
		return new Cursor(Instant.ofEpochMilli(epochMilli), UUID.randomUUID());
	}

	private static String tokenFor(String payload) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
	}

}

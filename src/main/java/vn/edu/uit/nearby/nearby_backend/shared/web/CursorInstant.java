package vn.edu.uit.nearby.nearby_backend.shared.web;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

/**
 * Text form of a time inside a pagination cursor, at the microsecond precision of a
 * PostgreSQL {@code timestamptz}. A cursor that kept only milliseconds made keyset pages
 * skip rows written within the same millisecond as the last row of a page.
 *
 * <p>
 * The form is {@code <epoch seconds>.<six digits of microseconds>}. A token without the
 * dot is a cursor issued before this form and is read as epoch milliseconds.
 */
public final class CursorInstant {

	private static final Pattern PRECISE = Pattern.compile("(-?\\d+)\\.(\\d{6})");

	private static final Pattern LEGACY_MILLIS = Pattern.compile("-?\\d+");

	private static final int NANOS_PER_MICRO = 1_000;

	private CursorInstant() {
	}

	/**
	 * @return the time truncated to microseconds, the precision the database stores
	 */
	public static Instant toStoredPrecision(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MICROS);
	}

	public static String format(Instant instant) {
		Instant stored = toStoredPrecision(instant);
		return stored.getEpochSecond() + "." + "%06d".formatted(stored.getNano() / NANOS_PER_MICRO);
	}

	/**
	 * @throws IllegalArgumentException when the text is neither form
	 */
	public static Instant parse(String text) {
		var precise = PRECISE.matcher(text);
		if (precise.matches()) {
			return Instant.ofEpochSecond(Long.parseLong(precise.group(1)),
					Long.parseLong(precise.group(2)) * NANOS_PER_MICRO);
		}
		if (LEGACY_MILLIS.matcher(text).matches()) {
			return Instant.ofEpochMilli(Long.parseLong(text));
		}
		throw new IllegalArgumentException("Not a cursor time: " + text);
	}

}

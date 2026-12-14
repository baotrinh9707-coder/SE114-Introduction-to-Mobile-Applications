package vn.edu.uit.nearby.nearby_backend.identity;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The days a W02 request covers, both inclusive, in Vietnam time (FR-AD-04 "Khoảng thời
 * gian").
 */
public record StatisticsWindow(LocalDate from, LocalDate to, StatisticsGranularity granularity) {

	public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	public Instant startInclusive() {
		return from.atStartOfDay(ZONE).toInstant();
	}

	public Instant endExclusive() {
		return to.plusDays(1).atStartOfDay(ZONE).toInstant();
	}

	/**
	 * SQL giving the first day of the bucket of a {@code timestamptz} column, for example
	 * {@code date_trunc('week', created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date}.
	 */
	public String bucketOfTimestamp(String column) {
		return "date_trunc('" + granularity.sqlUnit() + "', " + column + " AT TIME ZONE '" + ZONE.getId() + "')::date";
	}

	/**
	 * SQL giving the first day of the bucket of a {@code date} column already in Vietnam
	 * time.
	 */
	public String bucketOfDate(String column) {
		return "date_trunc('" + granularity.sqlUnit() + "', " + column + ")::date";
	}

}

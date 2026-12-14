package vn.edu.uit.nearby.nearby_backend.identity;

import java.util.Locale;

/**
 * Bucket size of the W02 statistics (FR-AD-04 "theo ngày/tuần/tháng"). A week starts on
 * Monday, a month on its first day, Vietnam time.
 */
public enum StatisticsGranularity {

	DAY, WEEK, MONTH;

	/**
	 * The PostgreSQL {@code date_trunc} unit.
	 */
	public String sqlUnit() {
		return name().toLowerCase(Locale.ROOT);
	}

}

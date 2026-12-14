package vn.edu.uit.nearby.nearby_backend.identity;

import java.time.LocalDate;

/**
 * One number of a {@link StatisticsSource}.
 *
 * @param key the breakdown value (a status, a payment method, a result), or
 * {@link #TOTAL} for a metric without breakdown
 * @param bucket the first day of the bucket, Vietnam time
 */
public record StatisticValue(StatisticMetric metric, String key, LocalDate bucket, long value) {

	public static final String TOTAL = "TOTAL";

	public static StatisticValue total(StatisticMetric metric, LocalDate bucket, long value) {
		return new StatisticValue(metric, TOTAL, bucket, value);
	}

}

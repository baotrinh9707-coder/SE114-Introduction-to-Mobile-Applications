package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.StatisticMetric;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticValue;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsGranularity;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsSource;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * The W02 dashboard (UC-AD-15, FR-AD-04): every {@link StatisticsSource} counts its own
 * module, this service lays the numbers out per day, week or month. A bucket or a metric
 * without data shows 0.
 */
@Service
public class StatisticsService {

	static final int MAX_DAYS = 366;

	private static final String ACCEPTED = "ACCEPTED";

	private static final String REJECTED = "REJECTED";

	private final List<StatisticsSource> sources;

	public StatisticsService(List<StatisticsSource> sources) {
		this.sources = List.copyOf(sources);
	}

	/**
	 * @throws InvalidRequestException {@code INVALID_STATISTICS_RANGE} when {@code from}
	 * is after {@code to} or the range is longer than 366 days
	 */
	@Transactional(readOnly = true)
	public StatisticsReport report(StatisticsWindow window) {
		long days = ChronoUnit.DAYS.between(window.from(), window.to()) + 1;
		if (days < 1 || days > MAX_DAYS) {
			throw new InvalidRequestException(ErrorCodes.INVALID_STATISTICS_RANGE,
					"from must not be after to, and the range must not exceed " + MAX_DAYS + " days.");
		}
		Map<LocalDate, Map<StatisticMetric, Map<String, Long>>> byBucket = new TreeMap<>();
		for (LocalDate start = bucketStart(window.from(), window.granularity()); !start
			.isAfter(window.to()); start = next(start, window.granularity())) {
			byBucket.put(start, new TreeMap<>());
		}
		sources.stream()
			.flatMap(source -> source.collect(window).stream())
			.filter(value -> byBucket.containsKey(value.bucket()))
			.forEach(value -> byBucket.get(value.bucket())
				.computeIfAbsent(value.metric(), metric -> new TreeMap<>())
				.merge(value.key(), value.value(), Long::sum));
		List<StatisticsBucket> buckets = new ArrayList<>();
		byBucket.forEach((start, metrics) -> buckets.add(bucket(start, metrics)));
		return new StatisticsReport(window.from(), window.to(), window.granularity(), buckets);
	}

	private static StatisticsBucket bucket(LocalDate start, Map<StatisticMetric, Map<String, Long>> metrics) {
		Map<String, Long> verifications = breakdown(metrics, StatisticMetric.AREA_VERIFICATIONS_BY_RESULT);
		long accepted = verifications.getOrDefault(ACCEPTED, 0L);
		long decided = accepted + verifications.getOrDefault(REJECTED, 0L);
		return new StatisticsBucket(start, total(metrics, StatisticMetric.ACTIVE_USERS),
				total(metrics, StatisticMetric.NEW_USERS), total(metrics, StatisticMetric.NEW_LISTINGS),
				breakdown(metrics, StatisticMetric.TRANSACTIONS_BY_STATUS),
				breakdown(metrics, StatisticMetric.GMV_BY_PAYMENT_METHOD), verifications,
				decided == 0 ? 0 : (double) accepted / decided, total(metrics, StatisticMetric.REPORTS));
	}

	private static long total(Map<StatisticMetric, Map<String, Long>> metrics, StatisticMetric metric) {
		return breakdown(metrics, metric).values().stream().mapToLong(Long::longValue).sum();
	}

	private static Map<String, Long> breakdown(Map<StatisticMetric, Map<String, Long>> metrics,
			StatisticMetric metric) {
		return Map.copyOf(metrics.getOrDefault(metric, Map.of()));
	}

	static LocalDate bucketStart(LocalDate day, StatisticsGranularity granularity) {
		return switch (granularity) {
			case DAY -> day;
			case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
			case MONTH -> day.withDayOfMonth(1);
		};
	}

	private static LocalDate next(LocalDate start, StatisticsGranularity granularity) {
		return switch (granularity) {
			case DAY -> start.plusDays(1);
			case WEEK -> start.plusWeeks(1);
			case MONTH -> start.plusMonths(1);
		};
	}

	public record StatisticsReport(LocalDate from, LocalDate to, StatisticsGranularity granularity,
			List<StatisticsBucket> buckets) {

	}

	/**
	 * @param start first day of the bucket (a week starts on Monday); the first and last
	 * buckets may reach outside the range, only days inside it are counted
	 * @param activeUsers distinct end users active in the bucket (DAU for a day)
	 * @param transactionsByStatus transactions created in the bucket by current status; a
	 * missing status is 0
	 * @param gmvByPaymentMethod VND of the transactions completed in the bucket
	 * @param verificationSuccessRate ACCEPTED / (ACCEPTED + REJECTED), 0 without attempts
	 */
	public record StatisticsBucket(LocalDate start, long activeUsers, long newUsers, long newListings,
			Map<String, Long> transactionsByStatus, Map<String, Long> gmvByPaymentMethod,
			Map<String, Long> areaVerificationsByResult, double verificationSuccessRate, long reports) {

	}

}

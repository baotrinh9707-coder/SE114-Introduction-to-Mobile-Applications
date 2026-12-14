package vn.edu.uit.nearby.nearby_backend.transaction.infrastructure;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.StatisticMetric;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticValue;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsSource;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;

/**
 * W02 "giao dịch theo trạng thái" and "GMV theo phương thức thanh toán" (FR-AD-04,
 * register AD-W1): transactions created by their current status, and the agreed price of
 * the transactions completed by payment method.
 */
@Component
class TransactionStatistics implements StatisticsSource {

	private final JdbcClient jdbc;

	TransactionStatistics(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<StatisticValue> collect(StatisticsWindow window) {
		List<StatisticValue> values = new ArrayList<>(
				grouped(window, StatisticMetric.TRANSACTIONS_BY_STATUS, "created_at", "status", "count(*)", "TRUE"));
		values.addAll(grouped(window, StatisticMetric.GMV_BY_PAYMENT_METHOD, "completed_at", "payment_method",
				"sum(current_price)", "status = 'COMPLETED'"));
		return values;
	}

	private List<StatisticValue> grouped(StatisticsWindow window, StatisticMetric metric, String timeColumn,
			String keyColumn, String aggregate, String condition) {
		return jdbc
			.sql("SELECT " + window.bucketOfTimestamp(timeColumn) + " AS bucket, " + keyColumn + " AS k, " + aggregate
					+ " AS n FROM transactions WHERE " + condition + " AND " + timeColumn + " >= :start AND "
					+ timeColumn + " < :end GROUP BY 1, 2")
			.param("start", Timestamp.from(window.startInclusive()))
			.param("end", Timestamp.from(window.endExclusive()))
			.query((rs, row) -> new StatisticValue(metric, rs.getString("k"), rs.getDate("bucket").toLocalDate(),
					rs.getLong("n")))
			.list();
	}

}

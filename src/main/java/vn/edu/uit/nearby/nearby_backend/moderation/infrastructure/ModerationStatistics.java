package vn.edu.uit.nearby.nearby_backend.moderation.infrastructure;

import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.StatisticMetric;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticValue;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsSource;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;

/**
 * W02 "số báo cáo" (FR-AD-04, register AD-W1): reports filed per bucket.
 */
@Component
class ModerationStatistics implements StatisticsSource {

	private final JdbcClient jdbc;

	ModerationStatistics(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<StatisticValue> collect(StatisticsWindow window) {
		return jdbc
			.sql("SELECT " + window.bucketOfTimestamp("created_at") + " AS bucket, count(*) AS n "
					+ "FROM reports WHERE created_at >= :start AND created_at < :end GROUP BY 1")
			.param("start", Timestamp.from(window.startInclusive()))
			.param("end", Timestamp.from(window.endExclusive()))
			.query((rs, row) -> StatisticValue.total(StatisticMetric.REPORTS, rs.getDate("bucket").toLocalDate(),
					rs.getLong("n")))
			.list();
	}

}

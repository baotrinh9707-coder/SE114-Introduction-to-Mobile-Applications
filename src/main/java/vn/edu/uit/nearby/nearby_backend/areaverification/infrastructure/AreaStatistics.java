package vn.edu.uit.nearby.nearby_backend.areaverification.infrastructure;

import java.sql.Timestamp;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.StatisticMetric;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticValue;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsSource;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;

/**
 * W02 "tỉ lệ xác minh thành công/từ chối" (FR-AD-04, register AD-W1): verification
 * attempts by result.
 */
@Component
class AreaStatistics implements StatisticsSource {

	private final JdbcClient jdbc;

	AreaStatistics(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<StatisticValue> collect(StatisticsWindow window) {
		return jdbc
			.sql("SELECT " + window.bucketOfTimestamp("created_at") + " AS bucket, result, count(*) AS n "
					+ "FROM area_verifications WHERE created_at >= :start AND created_at < :end GROUP BY 1, 2")
			.param("start", Timestamp.from(window.startInclusive()))
			.param("end", Timestamp.from(window.endExclusive()))
			.query((rs, row) -> new StatisticValue(StatisticMetric.AREA_VERIFICATIONS_BY_RESULT, rs.getString("result"),
					rs.getDate("bucket").toLocalDate(), rs.getLong("n")))
			.list();
	}

}

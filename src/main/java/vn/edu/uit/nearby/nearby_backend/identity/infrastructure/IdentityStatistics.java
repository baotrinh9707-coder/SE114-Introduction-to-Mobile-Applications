package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.sql.Date;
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
 * Identity's figures of W02 (FR-AD-04): active and new end users. Admin accounts are not
 * users of the marketplace and are left out.
 */
@Component
class IdentityStatistics implements StatisticsSource {

	private final JdbcClient jdbc;

	IdentityStatistics(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<StatisticValue> collect(StatisticsWindow window) {
		List<StatisticValue> values = new ArrayList<>();
		values.addAll(jdbc
			.sql("SELECT " + window.bucketOfDate("d.day") + " AS bucket, count(DISTINCT d.user_id) AS n "
					+ "FROM user_activity_days d JOIN users u ON u.id = d.user_id "
					+ "WHERE u.role = 'USER' AND d.day BETWEEN :from AND :to GROUP BY 1")
			.param("from", Date.valueOf(window.from()))
			.param("to", Date.valueOf(window.to()))
			.query((rs, row) -> StatisticValue.total(StatisticMetric.ACTIVE_USERS, rs.getDate("bucket").toLocalDate(),
					rs.getLong("n")))
			.list());
		values.addAll(jdbc
			.sql("SELECT " + window.bucketOfTimestamp("created_at") + " AS bucket, count(*) AS n "
					+ "FROM users WHERE role = 'USER' AND created_at >= :start AND created_at < :end GROUP BY 1")
			.param("start", Timestamp.from(window.startInclusive()))
			.param("end", Timestamp.from(window.endExclusive()))
			.query((rs, row) -> StatisticValue.total(StatisticMetric.NEW_USERS, rs.getDate("bucket").toLocalDate(),
					rs.getLong("n")))
			.list());
		return values;
	}

}

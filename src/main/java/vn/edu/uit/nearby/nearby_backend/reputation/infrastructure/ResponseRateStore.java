package vn.edu.uit.nearby.nearby_backend.reputation.infrastructure;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Writes {@code user_trade_stats.response_rate} only (UC-SY-17). The entity maps the
 * column read-only, so a score recomputation never overwrites it, and these statements
 * never touch {@code version}, so they never make a recomputation fail.
 */
@Repository
public class ResponseRateStore {

	private final JdbcClient jdbc;

	public ResponseRateStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Sets the rate of each user, creating the 50 / NEW row of a user who has none yet
	 * (plan D10 baseline), and clears the rate of everyone else.
	 * @return rows written
	 */
	public int replaceAll(Map<UUID, BigDecimal> rates, BigDecimal baselineScore, Instant now) {
		int written = 0;
		for (Map.Entry<UUID, BigDecimal> rate : rates.entrySet()) {
			written += jdbc.sql("""
					INSERT INTO user_trade_stats (user_id, current_score, current_tier, response_rate, updated_at)
					VALUES (:userId, :score, 'NEW', :rate, :now)
					ON CONFLICT (user_id) DO UPDATE SET response_rate = EXCLUDED.response_rate
					""")
				.param("userId", rate.getKey())
				.param("score", baselineScore)
				.param("rate", rate.getValue())
				.param("now", Timestamp.from(now))
				.update();
		}
		written += jdbc.sql("""
				UPDATE user_trade_stats SET response_rate = NULL
				WHERE response_rate IS NOT NULL AND NOT (user_id = ANY (:userIds))
				""").param("userIds", rates.keySet().toArray(UUID[]::new)).update();
		return written;
	}

}

package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@code users.last_active_at} and {@code user_activity_days} (FR-AD-04 DAU, plan D13).
 * Plain SQL so the activity stamp never touches the account's optimistic lock; an unknown
 * user id changes nothing.
 */
@Repository
public class UserActivityStore {

	private final JdbcClient jdbc;

	UserActivityStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void recordActivity(UUID userId, Instant at, LocalDate day) {
		jdbc.sql("UPDATE users SET last_active_at = :at WHERE id = :id")
			.param("at", Timestamp.from(at.truncatedTo(ChronoUnit.MILLIS)))
			.param("id", userId)
			.update();
		jdbc.sql("""
				INSERT INTO user_activity_days (user_id, day)
				SELECT id, :day FROM users WHERE id = :id
				ON CONFLICT (user_id, day) DO NOTHING
				""").param("day", Date.valueOf(day)).param("id", userId).update();
	}

}

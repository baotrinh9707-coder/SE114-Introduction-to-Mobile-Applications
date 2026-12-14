package vn.edu.uit.nearby.nearby_backend.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import vn.edu.uit.nearby.nearby_backend.identity.application.admin.SuspensionExpiryJob;
import vn.edu.uit.nearby.nearby_backend.identity.domain.PhoneNumber;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * NFR-20 (register X-W2) against PostgreSQL: while another instance holds a job's lock in
 * the {@code shedlock} table the job does nothing here; once the lock is free it runs and
 * leaves its own row. Lock times are UTC wall time (V22 comment).
 */
@IntegrationTest
class SchedulerLockIntegrationTests {

	private static final String LOCK = "identity.SuspensionExpiryJob.liftExpiredSuspensions";

	@Autowired
	SuspensionExpiryJob job;

	@Autowired
	UserRepository users;

	@Autowired
	JdbcClient jdbc;

	@AfterEach
	void freeTheLock() {
		jdbc.sql("DELETE FROM shedlock WHERE name = :name").param("name", LOCK).update();
	}

	private UUID expiredSuspension() {
		UUID id = users.save(User.register(
				PhoneNumber.of("+8486" + String.format("%07d", ThreadLocalRandom.current().nextInt(10_000_000))),
				"{noop}x", "Người dùng", Instant.now()))
			.getId();
		jdbc.sql("UPDATE users SET status = 'SUSPENDED', suspended_until = :until WHERE id = :id")
			.param("until", java.sql.Timestamp.from(Instant.now().minus(1, ChronoUnit.MINUTES)))
			.param("id", id)
			.update();
		return id;
	}

	private String status(UUID id) {
		return jdbc.sql("SELECT status FROM users WHERE id = :id").param("id", id).query(String.class).single();
	}

	@Test
	@DisplayName("NFR-20: a job whose lock another instance holds is skipped; after the lock ends it runs")
	void secondInstanceSkips() {
		UUID suspended = expiredSuspension();
		jdbc.sql("""
				INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
				VALUES (:name, timezone('utc', now()) + interval '5 minutes', timezone('utc', now()), 'other-instance')
				ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_by = EXCLUDED.locked_by
				""").param("name", LOCK).update();

		job.liftExpiredSuspensions();
		assertThat(status(suspended)).isEqualTo("SUSPENDED");

		jdbc.sql("UPDATE shedlock SET lock_until = timezone('utc', now()) - interval '1 second' WHERE name = :name")
			.param("name", LOCK)
			.update();
		job.liftExpiredSuspensions();

		assertThat(status(suspended)).isEqualTo("ACTIVE");
		assertThat(jdbc.sql("SELECT locked_by FROM shedlock WHERE name = :name")
			.param("name", LOCK)
			.query(String.class)
			.single()).isNotEqualTo("other-instance");
	}

}

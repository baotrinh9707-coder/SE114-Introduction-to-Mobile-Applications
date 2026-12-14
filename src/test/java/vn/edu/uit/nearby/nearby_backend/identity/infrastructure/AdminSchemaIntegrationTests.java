package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.PhoneNumber;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * V21: {@code user_roles}, the TOTP and activity columns,
 * {@code refresh_tokens.client_type} and the append-only {@code audit_log} of the data
 * dictionary (FR-AD-01..04, plan A0, D12, D13).
 */
@IntegrationTest
class AdminSchemaIntegrationTests {

	@Autowired
	JdbcClient jdbc;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Autowired
	UserRepository users;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	AuditLogStore auditLog;

	@Test
	@DisplayName("FR-AD-03: audit.retention_months = 12 is seeded (tab:params)")
	void retentionParameterIsSeeded() {
		assertThat(jdbc.sql("SELECT value FROM app_parameters WHERE key = 'audit.retention_months'")
			.query(String.class)
			.single()).isEqualTo("12");
	}

	@Test
	@DisplayName("FR-AD-02: user_roles accepts the four roles only")
	void userRolesAcceptsTheFourRolesOnly() {
		User admin = admin();

		insertRole(admin.getId(), "MODERATOR");
		insertRole(admin.getId(), "FINANCE");
		insertRole(admin.getId(), "SUPPORT");
		insertRole(admin.getId(), "SUPER_ADMIN");

		assertThatThrownBy(() -> insertRole(admin.getId(), "ADMIN"))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	@DisplayName("FR-AD-01: only an ADMIN account may hold a TOTP seed")
	void totpSeedOnlyOnAdminAccounts() {
		String phone = "+849" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);
		User user = users.saveAndFlush(
				User.register(PhoneNumber.of(phone), passwordEncoder.encode("Secret123"), "Plain User", Instant.now()));

		assertThatThrownBy(() -> jdbc.sql("UPDATE users SET totp_secret_enc = '\\x01' WHERE id = :id")
			.param("id", user.getId())
			.update()).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	@DisplayName("FR-AD-01: refresh_tokens.client_type defaults to ANDROID and accepts ADMIN_WEB only besides")
	void refreshTokenClientType() {
		User admin = admin();
		UUID id = UUID.randomUUID();
		jdbc.sql("""
				INSERT INTO refresh_tokens (id, user_id, token_hash, family_id, expires_at)
				VALUES (:id, :user, :hash, :family, now() + interval '1 day')""")
			.param("id", id)
			.param("user", admin.getId())
			.param("hash", UUID.randomUUID().toString().replace("-", ""))
			.param("family", UUID.randomUUID())
			.update();

		assertThat(jdbc.sql("SELECT client_type FROM refresh_tokens WHERE id = :id")
			.param("id", id)
			.query(String.class)
			.single()).isEqualTo("ANDROID");
		assertThatThrownBy(
				() -> jdbc.sql("UPDATE refresh_tokens SET client_type = 'IOS' WHERE id = :id").param("id", id).update())
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	@DisplayName("FR-AD-03 acceptance: the application role cannot UPDATE or DELETE audit_log rows")
	void auditLogIsAppendOnly() {
		String targetId = appendRow(Instant.now());

		assertThatThrownBy(() -> jdbc.sql("UPDATE audit_log SET reason = 'changed' WHERE target_id = :id")
			.param("id", targetId)
			.update()).isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM audit_log WHERE target_id = :id").param("id", targetId).update())
			.isInstanceOf(DataAccessException.class)
			.rootCause()
			.hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.sql("TRUNCATE audit_log").update()).isInstanceOf(DataAccessException.class);
		assertThat(countRows(targetId)).isOne();
	}

	@Test
	@DisplayName("plan D12: only the retention job's transaction may delete old rows, and never update them")
	void retentionPurgeDeletesOnlyInsideItsTransaction() {
		String old = appendRow(Instant.parse("2020-01-01T00:00:00Z"));
		String recent = appendRow(Instant.now());

		Integer deleted = transactionTemplate
			.execute(status -> auditLog.purgeOlderThan(Instant.parse("2020-06-01T00:00:00Z")));

		assertThat(deleted).isPositive();
		assertThat(countRows(old)).isZero();
		assertThat(countRows(recent)).isOne();
		assertThatThrownBy(
				() -> jdbc.sql("UPDATE audit_log SET reason = 'x' WHERE target_id = :id").param("id", recent).update())
			.isInstanceOf(DataAccessException.class);
	}

	@Test
	@DisplayName("plan D13: one activity row per user and day")
	void activityDayIsUnique() {
		User admin = admin();
		jdbc.sql("INSERT INTO user_activity_days (user_id, day) VALUES (:id, current_date)")
			.param("id", admin.getId())
			.update();

		assertThatThrownBy(() -> jdbc.sql("INSERT INTO user_activity_days (user_id, day) VALUES (:id, current_date)")
			.param("id", admin.getId())
			.update()).isInstanceOf(DataIntegrityViolationException.class);
	}

	private User admin() {
		return users.saveAndFlush(User.administrator(EmailAddress.of("schema-" + UUID.randomUUID() + "@example.com"),
				passwordEncoder.encode("Secret123"), "Schema Admin", Instant.now()));
	}

	private void insertRole(UUID userId, String role) {
		jdbc.sql("INSERT INTO user_roles (user_id, role, granted_by, granted_at) VALUES (:id, :role, :id, now())")
			.param("id", userId)
			.param("role", role)
			.update();
	}

	private String appendRow(Instant at) {
		String targetId = UUID.randomUUID().toString();
		auditLog.append(new AuditRow(null, at.truncatedTo(ChronoUnit.MILLIS), null, null, "SCHEMA_TEST", "TEST",
				targetId, null, "{\"k\":1}", "because", "127.0.0.1", "JUnit", "req-1"));
		return targetId;
	}

	private int countRows(String targetId) {
		return jdbc.sql("SELECT count(*) FROM audit_log WHERE target_id = :id")
			.param("id", targetId)
			.query(Integer.class)
			.single();
	}

}

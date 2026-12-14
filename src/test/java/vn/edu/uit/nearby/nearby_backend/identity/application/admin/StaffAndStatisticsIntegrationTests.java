package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.uit.nearby.nearby_backend.identity.StatisticsGranularity;
import vn.edu.uit.nearby.nearby_backend.identity.StatisticsWindow;
import vn.edu.uit.nearby.nearby_backend.identity.application.ActivityTracker;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StaffAccountService.CreateStaffCommand;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StatisticsService.StatisticsBucket;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.StatisticsService.StatisticsReport;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountStatus;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.PhoneNumber;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * Staff accounts (UC-AD-17, FR-AD-02), the audit retention job (FR-AD-03) and the W02
 * statistics (UC-AD-15, FR-AD-04) against PostgreSQL and Redis.
 */
@IntegrationTest
class StaffAndStatisticsIntegrationTests {

	@Autowired
	StaffAccountService staff;

	@Autowired
	StatisticsService statistics;

	@Autowired
	AuditRetentionJob retentionJob;

	@Autowired
	ActivityTracker activityTracker;

	@Autowired
	UserRepository users;

	@Autowired
	UserRoleStore userRoles;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Autowired
	JdbcClient jdbc;

	@Nested
	@DisplayName("StaffAccountService (UC-AD-17)")
	class Staff {

		@Test
		@DisplayName("W16: a new staff account has its roles, must enrol TOTP and change password; one audit row")
		void createStaff() {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			String email = "staff-" + UUID.randomUUID() + "@example.com";

			StaffView created = staff.create(new CreateStaffCommand(superAdmin.getId(), email, "Moderator One",
					"TempPass123", Set.of(AdminRole.MODERATOR)));

			assertThat(created.roles()).containsExactly(AdminRole.MODERATOR);
			assertThat(created.totpEnrolled()).isFalse();
			assertThat(created.passwordChangeRequired()).isTrue();
			assertThat(auditActions(created.id())).containsExactly("STAFF_CREATED");
			assertThat(staff.list()).extracting(StaffView::id).contains(created.id());
		}

		@Test
		@DisplayName("W16: an email in use is 409 EMAIL_UNAVAILABLE; no role is 400")
		void createRefusals() {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			String email = superAdmin.emailAddress().orElseThrow().value();

			assertThatThrownBy(() -> staff.create(new CreateStaffCommand(superAdmin.getId(), email, "Twin",
					"TempPass123", Set.of(AdminRole.FINANCE))))
				.isInstanceOf(ConflictException.class);
			assertThatThrownBy(() -> staff.create(new CreateStaffCommand(superAdmin.getId(),
					"x-" + UUID.randomUUID() + "@example.com", "No Role", "TempPass123", Set.of())))
				.isInstanceOf(InvalidRequestException.class);
		}

		@Test
		@DisplayName("FR-AD-02: roles change with before/after in the audit row")
		void changeRoles() {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			User moderator = admin(AdminRole.MODERATOR);

			StaffView changed = staff.changeRoles(superAdmin.getId(), moderator.getId(),
					Set.of(AdminRole.FINANCE, AdminRole.MODERATOR));

			assertThat(changed.roles()).containsExactly(AdminRole.MODERATOR, AdminRole.FINANCE);
			assertThat(userRoles.rolesOf(moderator.getId())).containsExactlyInAnyOrder(AdminRole.MODERATOR,
					AdminRole.FINANCE);
			assertThat(jdbc.sql("SELECT before::text || after::text FROM audit_log WHERE target_id = :id")
				.param("id", moderator.getId().toString())
				.query(String.class)
				.single()).contains("MODERATOR").contains("FINANCE");
		}

		@Test
		@DisplayName("FR-AD-02 exception: removing the last active SUPER_ADMIN is 409 LAST_SUPER_ADMIN, nothing changes")
		void lastSuperAdminIsKept() {
			User onlySuperAdmin = admin(AdminRole.SUPER_ADMIN);
			disableEveryOtherSuperAdmin(onlySuperAdmin.getId());

			assertThatThrownBy(() -> staff.changeRoles(onlySuperAdmin.getId(), onlySuperAdmin.getId(),
					Set.of(AdminRole.MODERATOR)))
				.isInstanceOf(ConflictException.class)
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo("LAST_SUPER_ADMIN");
			assertThatThrownBy(() -> staff.disable(onlySuperAdmin.getId(), onlySuperAdmin.getId(), "leaving"))
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo("LAST_SUPER_ADMIN");
			assertThat(userRoles.rolesOf(onlySuperAdmin.getId())).containsExactly(AdminRole.SUPER_ADMIN);
			assertThat(auditActions(onlySuperAdmin.getId())).isEmpty();
		}

		@Test
		@DisplayName("W16: disable bans the account once (409 the second time); reset TOTP clears the seed")
		void disableAndResetTotp() {
			User superAdmin = admin(AdminRole.SUPER_ADMIN);
			User finance = admin(AdminRole.FINANCE);
			transactionTemplate.executeWithoutResult(status -> {
				User loaded = users.findById(finance.getId()).orElseThrow();
				loaded.enrolTotp(new byte[] { 1, 2, 3 }, Instant.now());
			});

			StaffView reset = staff.resetTotp(superAdmin.getId(), finance.getId(), "Lost phone");
			StaffView disabled = staff.disable(superAdmin.getId(), finance.getId(), "Left the company");

			assertThat(reset.totpEnrolled()).isFalse();
			assertThat(disabled.status()).isEqualTo(AccountStatus.BANNED);
			assertThatThrownBy(() -> staff.disable(superAdmin.getId(), finance.getId(), "again"))
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo("STAFF_STATUS_CONFLICT");
			assertThat(auditActions(finance.getId())).containsExactly("STAFF_TOTP_RESET", "STAFF_DISABLED");
			assertThatThrownBy(() -> staff.disable(superAdmin.getId(), UUID.randomUUID(), "x"))
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo("STAFF_NOT_FOUND");
		}

	}

	@Nested
	@DisplayName("AuditRetentionJob (FR-AD-03)")
	class Retention {

		@Test
		@DisplayName("rows older than audit.retention_months = 12 are deleted, newer ones kept; a rerun deletes nothing")
		void deletesOnlyRowsPastTwelveMonths() {
			Instant now = Instant.parse("2031-06-15T00:00:00Z");
			String old = UUID.randomUUID().toString();
			String kept = UUID.randomUUID().toString();
			insertAudit(old, Instant.parse("2030-06-14T00:00:00Z"));
			insertAudit(kept, Instant.parse("2030-06-16T00:00:00Z"));

			int deleted = retentionJob.runAt(now);

			assertThat(deleted).isPositive();
			assertThat(auditCount(old)).isZero();
			assertThat(auditCount(kept)).isOne();
			assertThat(retentionJob.runAt(now)).isZero();
		}

		@Test
		@DisplayName("the scheduled run works on the real clock")
		void scheduledRun() {
			retentionJob.run();
		}

	}

	@Nested
	@DisplayName("StatisticsService (UC-AD-15, FR-AD-04)")
	class Statistics {

		@Test
		@DisplayName("FR-AD-04 acceptance: the numbers match direct SQL on the same data")
		void matchesDirectSql() {
			LocalDate today = LocalDate.now(StatisticsWindow.ZONE);
			User user = endUser();
			activityTracker.touch(user.getId());
			activityTracker.touch(user.getId());

			StatisticsReport report = statistics.report(new StatisticsWindow(today, today, StatisticsGranularity.DAY));

			assertThat(report.buckets()).singleElement().satisfies(bucket -> {
				assertThat(bucket.start()).isEqualTo(today);
				assertThat(bucket.activeUsers()).isEqualTo(sqlCount("""
						SELECT count(DISTINCT d.user_id) FROM user_activity_days d JOIN users u ON u.id = d.user_id
						WHERE u.role = 'USER' AND d.day = :day""", today));
				assertThat(bucket.newUsers()).isEqualTo(sqlCount("""
						SELECT count(*) FROM users WHERE role = 'USER'
						AND (created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = :day""", today));
				assertThat(bucket.newListings()).isEqualTo(sqlCount(
						"""
								SELECT count(*) FROM listings WHERE (created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = :day""",
						today));
				assertThat(bucket.transactionsByStatus().values().stream().mapToLong(Long::longValue).sum())
					.isEqualTo(sqlCount("""
							SELECT count(*) FROM transactions
							WHERE (created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = :day""", today));
				assertThat(bucket.activeUsers()).isPositive();
			});
			assertThat(jdbc.sql("SELECT last_active_at FROM users WHERE id = :id")
				.param("id", user.getId())
				.query(Timestamp.class)
				.single()).isNotNull();
		}

		@Test
		@DisplayName("FR-AD-04 exception: a range without data shows 0 in every bucket; weeks start on Monday")
		void emptyRangeIsZero() {
			StatisticsReport report = statistics.report(new StatisticsWindow(LocalDate.of(2001, 1, 3),
					LocalDate.of(2001, 1, 16), StatisticsGranularity.WEEK));

			assertThat(report.buckets()).extracting(StatisticsBucket::start)
				.containsExactly(LocalDate.of(2001, 1, 1), LocalDate.of(2001, 1, 8), LocalDate.of(2001, 1, 15));
			assertThat(report.buckets()).allSatisfy(bucket -> {
				assertThat(bucket.activeUsers()).isZero();
				assertThat(bucket.newListings()).isZero();
				assertThat(bucket.reports()).isZero();
				assertThat(bucket.verificationSuccessRate()).isZero();
				assertThat(bucket.transactionsByStatus()).isEmpty();
			});
		}

		@Test
		@DisplayName("a month bucket starts on the 1st; from after to or more than 366 days is 400")
		void monthsAndInvalidRanges() {
			assertThat(statistics
				.report(new StatisticsWindow(LocalDate.of(2001, 1, 20), LocalDate.of(2001, 3, 2),
						StatisticsGranularity.MONTH))
				.buckets()).extracting(StatisticsBucket::start)
				.containsExactly(LocalDate.of(2001, 1, 1), LocalDate.of(2001, 2, 1), LocalDate.of(2001, 3, 1));
			assertThatThrownBy(() -> statistics.report(new StatisticsWindow(LocalDate.of(2001, 2, 1),
					LocalDate.of(2001, 1, 1), StatisticsGranularity.DAY)))
				.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> statistics.report(new StatisticsWindow(LocalDate.of(2001, 1, 1),
					LocalDate.of(2002, 1, 3), StatisticsGranularity.DAY)))
				.isInstanceOf(InvalidRequestException.class);
		}

	}

	private long sqlCount(String sql, LocalDate day) {
		JdbcClient.StatementSpec statement = jdbc.sql(sql);
		if (sql.contains(":day")) {
			statement = statement.param("day", Date.valueOf(day));
		}
		return statement.query(Long.class).single();
	}

	private User admin(AdminRole... roles) {
		User admin = users
			.saveAndFlush(User.administrator(EmailAddress.of("staff-test-" + UUID.randomUUID() + "@example.com"),
					passwordEncoder.encode("Secret123"), "Staff Test", Instant.now()));
		transactionTemplate.executeWithoutResult(
				status -> userRoles.replace(admin.getId(), Set.of(roles), admin.getId(), Instant.now()));
		return admin;
	}

	private User endUser() {
		String phone = "+849" + (10_000_000 + Math.floorMod(UUID.randomUUID().hashCode(), 89_999_999));
		return users.saveAndFlush(
				User.register(PhoneNumber.of(phone), passwordEncoder.encode("Secret123"), "Stats User", Instant.now()));
	}

	private void disableEveryOtherSuperAdmin(UUID keep) {
		jdbc.sql("""
				UPDATE users SET status = 'BANNED'
				WHERE id <> :keep AND id IN (SELECT user_id FROM user_roles WHERE role = 'SUPER_ADMIN')""")
			.param("keep", keep)
			.update();
	}

	private List<String> auditActions(UUID targetId) {
		return jdbc.sql("SELECT action FROM audit_log WHERE target_id = :id ORDER BY id")
			.param("id", targetId.toString())
			.query(String.class)
			.list();
	}

	private void insertAudit(String targetId, Instant at) {
		jdbc.sql("""
				INSERT INTO audit_log (created_at, action, target_type, target_id, after)
				VALUES (:at, 'RETENTION_TEST', 'TEST', :id, CAST(:after AS jsonb))""")
			.param("at", Timestamp.from(at))
			.param("id", targetId)
			.param("after", "{}")
			.update();
	}

	private int auditCount(String targetId) {
		return jdbc.sql("SELECT count(*) FROM audit_log WHERE target_id = :id")
			.param("id", targetId)
			.query(Integer.class)
			.single();
	}

}

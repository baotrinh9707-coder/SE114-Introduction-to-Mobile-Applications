package vn.edu.uit.nearby.nearby_backend.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

/**
 * Admin Console session limits (FR-AD-01, plan D17) and staff roles (FR-AD-02, UC-AD-17).
 */
class AdminAccountRulesTests {

	@Nested
	@DisplayName("AdminSessionPolicy")
	class SessionPolicy {

		private final AdminSessionPolicy policy = new AdminSessionPolicy(Duration.ofMinutes(30), Duration.ofHours(8));

		private final Instant login = Instant.parse("2026-12-01T01:00:00Z");

		@ParameterizedTest(name = "idle {0} s after the last refresh: active = {1}")
		@DisplayName("FR-AD-01 acceptance: 30:00 idle is accepted, 30:01 and 31:00 are refused")
		@CsvSource({ "0, true", "1799, true", "1800, true", "1801, false", "1860, false" })
		void idleTimeout(long idleSeconds, boolean isActive) {
			Instant lastRefresh = login.plus(Duration.ofHours(2));

			assertThat(policy.isActiveAt(login, lastRefresh, lastRefresh.plusSeconds(idleSeconds))).isEqualTo(isActive);
		}

		@Test
		@DisplayName("FR-AD-01: a busy session ends 8 h after login (8:00:00 accepted, 8:00:01 refused)")
		void absoluteLimit() {
			Instant end = login.plus(Duration.ofHours(8));

			assertThat(policy.isActiveAt(login, end.minusSeconds(60), end)).isTrue();
			assertThat(policy.isActiveAt(login, end.minusSeconds(60), end.plusSeconds(1))).isFalse();
		}

		@Test
		@DisplayName("an access token never outlives the 8 h session")
		void accessTokenExpiryIsCapped() {
			Duration ttl = Duration.ofMinutes(15);

			assertThat(policy.accessTokenExpiry(login, login, ttl)).isEqualTo(login.plus(ttl));
			assertThat(policy.accessTokenExpiry(login, login.plus(Duration.ofMinutes(470)), ttl))
				.isEqualTo(login.plus(Duration.ofHours(8)));
		}

		@Test
		@DisplayName("an idle timeout longer than the session or not positive is refused")
		void invalidLimits() {
			assertThatThrownBy(() -> new AdminSessionPolicy(Duration.ZERO, Duration.ofHours(8)))
				.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new AdminSessionPolicy(Duration.ofHours(9), Duration.ofHours(8)))
				.isInstanceOf(IllegalArgumentException.class);
		}

	}

	@Nested
	@DisplayName("User: admin second factor and forced password change")
	class AdminUser {

		@Test
		@DisplayName("ch6, D15: a new admin must change its password and has no TOTP yet")
		void newAdminMustEnrolAndChangePassword() {
			User admin = UserFixtures.admin();

			assertThat(admin.isPasswordChangeRequired()).isTrue();
			assertThat(admin.hasTotp()).isFalse();

			admin.changePassword("new-hash", UserFixtures.NOW);

			assertThat(admin.isPasswordChangeRequired()).isFalse();
		}

		@Test
		@DisplayName("FR-AD-01: the encrypted seed is kept, copied out and can be reset (W16)")
		void enrolAndReset() {
			User admin = UserFixtures.admin();
			byte[] encrypted = { 1, 2, 3 };

			admin.enrolTotp(encrypted, UserFixtures.NOW);
			encrypted[0] = 9;

			assertThat(admin.hasTotp()).isTrue();
			assertThat(admin.encryptedTotpSecret())
				.hasValueSatisfying(bytes -> assertThat(bytes).containsExactly(1, 2, 3));
			admin.resetTotp(UserFixtures.NOW);
			assertThat(admin.hasTotp()).isFalse();
		}

		@Test
		@DisplayName("ch4: only an ADMIN account holds a TOTP seed")
		void regularUsersHaveNoSecondFactor() {
			assertThatThrownBy(() -> UserFixtures.activeUser().enrolTotp(new byte[] { 1 }, UserFixtures.NOW))
				.isInstanceOf(IllegalStateException.class);
		}

	}

	@Nested
	@DisplayName("StaffRoles")
	class Roles {

		@Test
		@DisplayName("UC-AD-17: a staff account needs at least one role")
		void needsARole() {
			assertThatThrownBy(() -> new StaffRoles(Set.of())).isInstanceOf(InvalidRequestException.class);
			assertThat(new StaffRoles(Set.of(AdminRole.SUPER_ADMIN, AdminRole.FINANCE)).isSuperAdmin()).isTrue();
			assertThat(new StaffRoles(Set.of(AdminRole.MODERATOR)).isSuperAdmin()).isFalse();
		}

		@Test
		@DisplayName("FR-AD-02: taking SUPER_ADMIN from the last active one is 409 LAST_SUPER_ADMIN")
		void lastSuperAdminIsKept() {
			Set<AdminRole> superAdmin = Set.of(AdminRole.SUPER_ADMIN);

			assertThatThrownBy(() -> StaffRoles.ensureSuperAdminRemains(superAdmin, false, 1))
				.isInstanceOf(ConflictException.class)
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo("LAST_SUPER_ADMIN");
		}

		@Test
		@DisplayName("FR-AD-02: with a second SUPER_ADMIN, or when the role stays, the change is allowed")
		void otherChangesAreAllowed() {
			assertThatCode(() -> StaffRoles.ensureSuperAdminRemains(Set.of(AdminRole.SUPER_ADMIN), false, 2))
				.doesNotThrowAnyException();
			assertThatCode(() -> StaffRoles.ensureSuperAdminRemains(Set.of(AdminRole.SUPER_ADMIN), true, 1))
				.doesNotThrowAnyException();
			assertThatCode(() -> StaffRoles.ensureSuperAdminRemains(Set.of(AdminRole.MODERATOR), false, 1))
				.doesNotThrowAnyException();
		}

	}

}

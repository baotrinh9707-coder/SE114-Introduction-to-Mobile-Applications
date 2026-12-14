package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static vn.edu.uit.nearby.nearby_backend.identity.domain.UserFixtures.NOW;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import vn.edu.uit.nearby.nearby_backend.identity.SanctionLifted;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionType;
import vn.edu.uit.nearby.nearby_backend.identity.UserSanctioned;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.UserSessions;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountStatus;
import vn.edu.uit.nearby.nearby_backend.identity.domain.RevokeReason;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.UserFixtures;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * Identity's side of a moderation sanction (moderation plan D1, FR-MD-05, BR-14): the
 * account status, its sessions and the events other modules react to.
 */
@ExtendWith(MockitoExtension.class)
class AccountSanctionServiceTests {

	private static final UUID MODERATOR = UUID.randomUUID();

	@Mock
	UserRepository users;

	@Mock
	UserSessions sessions;

	@Mock
	ApplicationEventPublisher events;

	private AccountSanctionService accounts;

	@BeforeEach
	void createService() {
		accounts = new AccountSanctionService(users, sessions, events, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private User givenUser(User user) {
		when(users.getRequired(user.getId())).thenReturn(user);
		return user;
	}

	private static String codeOf(Throwable ex) {
		return ((BusinessException) ex).getCode();
	}

	@Test
	@DisplayName("a ban ends every session and publishes UserSanctioned BAN")
	void bans() {
		User user = givenUser(UserFixtures.activeUser());

		accounts.ban(user.getId());

		assertThat(user.getStatus()).isEqualTo(AccountStatus.BANNED);
		verify(sessions).endAll(user.getId(), RevokeReason.SANCTION);
		verify(events).publishEvent(new UserSanctioned(user.getId(), SanctionType.BAN, null, NOW));
	}

	@Test
	@DisplayName("banning a suspended account makes it permanent")
	void bansSuspended() {
		User user = givenUser(UserFixtures.suspendedUntil(NOW.plus(Duration.ofDays(7))));

		accounts.ban(user.getId());

		assertThat(user.getStatus()).isEqualTo(AccountStatus.BANNED);
		assertThat(user.getSuspendedUntil()).isNull();
	}

	@Test
	@DisplayName("a suspension ends every session and publishes UserSanctioned SUSPENSION with its end")
	void suspends() {
		User user = givenUser(UserFixtures.activeUser());
		Instant until = NOW.plus(Duration.ofDays(7));

		accounts.suspend(user.getId(), until);

		assertThat(user.getStatus()).isEqualTo(AccountStatus.SUSPENDED);
		assertThat(user.getSuspendedUntil()).isEqualTo(until);
		verify(sessions).endAll(user.getId(), RevokeReason.SANCTION);
		verify(events).publishEvent(new UserSanctioned(user.getId(), SanctionType.SUSPENSION, until, NOW));
	}

	@Test
	@DisplayName("suspending a banned account is 409 ACCOUNT_STATUS_CONFLICT and changes nothing")
	void refusesSuspendingBanned() {
		User user = givenUser(UserFixtures.activeUser());
		user.ban(NOW);

		assertThatThrownBy(() -> accounts.suspend(user.getId(), NOW.plus(Duration.ofDays(1))))
			.isInstanceOf(ConflictException.class)
			.extracting(AccountSanctionServiceTests::codeOf)
			.isEqualTo("ACCOUNT_STATUS_CONFLICT");
		verifyNoInteractions(sessions, events);
	}

	@Test
	@DisplayName("restore lifts the sanction and publishes SanctionLifted; an unsanctioned account is left alone")
	void restores() {
		User user = givenUser(UserFixtures.suspendedUntil(NOW.plus(Duration.ofDays(7))));
		User active = givenUser(UserFixtures.activeUser("0944444444"));

		accounts.restore(user.getId());
		accounts.restore(active.getId());

		assertThat(user.getStatus()).isEqualTo(AccountStatus.ACTIVE);
		verify(events).publishEvent(new SanctionLifted(user.getId(), NOW));
		verifyNoInteractions(sessions);
	}

	@Test
	@DisplayName("BR-15: a staff account or one's own account is 403 ADMIN_TARGET_FORBIDDEN")
	void refusesStaffAndSelf() {
		User admin = givenUser(UserFixtures.admin());
		User self = givenUser(UserFixtures.activeUser("0955555555"));

		assertThatThrownBy(() -> accounts.requireSanctionable(admin.getId(), MODERATOR))
			.extracting(AccountSanctionServiceTests::codeOf)
			.isEqualTo("ADMIN_TARGET_FORBIDDEN");
		assertThatThrownBy(() -> accounts.requireSanctionable(self.getId(), self.getId()))
			.extracting(AccountSanctionServiceTests::codeOf)
			.isEqualTo("ADMIN_TARGET_FORBIDDEN");
	}

}

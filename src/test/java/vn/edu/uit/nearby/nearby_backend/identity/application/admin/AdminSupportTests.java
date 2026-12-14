package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static vn.edu.uit.nearby.nearby_backend.identity.domain.UserFixtures.NOW;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.edu.uit.nearby.nearby_backend.identity.SanctionLifted;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionType;
import vn.edu.uit.nearby.nearby_backend.identity.UserSanctioned;
import vn.edu.uit.nearby.nearby_backend.identity.application.IdentityParametersFixture;
import vn.edu.uit.nearby.nearby_backend.identity.application.IdentityProperties;
import vn.edu.uit.nearby.nearby_backend.identity.application.IdentityProperties.BootstrapAdmin;
import vn.edu.uit.nearby.nearby_backend.identity.application.account.PasswordPolicyFixture;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.LockedAccountRegistry;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.UserRole;
import vn.edu.uit.nearby.nearby_backend.identity.domain.password.WeakPasswordException;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

@ExtendWith(MockitoExtension.class)
class AdminSupportTests {

	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@Mock
	LockedAccountRegistry lockedAccounts;

	@Mock
	UserRepository users;

	@Mock
	PasswordEncoder passwordEncoder;

	@Mock
	UserRoleStore userRoles;

	@Test
	void sanctionedAccountIsMarkedLockedAndLiftedAccountIsCleared() {
		LockedAccountSynchronizer synchronizer = new LockedAccountSynchronizer(lockedAccounts);
		UUID userId = UUID.randomUUID();

		synchronizer.onUserSanctioned(new UserSanctioned(userId, SanctionType.SUSPENSION, NOW, NOW));
		synchronizer.onSanctionLifted(new SanctionLifted(userId, NOW));

		verify(lockedAccounts).markLocked(userId);
		verify(lockedAccounts).clear(userId);
	}

	@Test
	void bootstrapAdminIsCreatedWhenConfiguredAndMissing() {
		when(users.existsByEmail("root@nearby.vn")).thenReturn(false);
		when(passwordEncoder.encode("Admin12345")).thenReturn("hash");
		when(users.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

		initializer(new BootstrapAdmin("Root@Nearby.vn", "Admin12345", "Root")).createBootstrapAdmin();

		ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
		verify(users).saveAndFlush(saved.capture());
		User admin = saved.getValue();
		assertThat(admin.getRole()).isEqualTo(UserRole.ADMIN);
		assertThat(admin.emailAddress()).contains(EmailAddress.of("root@nearby.vn"));
		assertThat(admin.hasVerifiedEmail()).isTrue();
		assertThat(admin.isPasswordChangeRequired()).isTrue();
		assertThat(admin.hasTotp()).isFalse();
		verify(userRoles).replace(admin.getId(), Set.of(AdminRole.SUPER_ADMIN), admin.getId(), NOW);
	}

	@Test
	void existingBootstrapAdminIsLeftAlone() {
		when(users.existsByEmail("root@nearby.vn")).thenReturn(true);

		initializer(new BootstrapAdmin("root@nearby.vn", "Admin12345", "Root")).createBootstrapAdmin();

		verify(users, never()).saveAndFlush(any());
	}

	@Test
	void nothingIsCreatedWithoutConfiguration() {
		initializer(new BootstrapAdmin("", "", "Root")).createBootstrapAdmin();
		initializer(null).createBootstrapAdmin();

		verify(users, never()).existsByEmail(any());
	}

	@Test
	void weakBootstrapPasswordFailsStartupLoudly() {
		when(users.existsByEmail("root@nearby.vn")).thenReturn(false);

		assertThatThrownBy(
				() -> initializer(new BootstrapAdmin("root@nearby.vn", "admin", "Root")).createBootstrapAdmin())
			.isInstanceOf(WeakPasswordException.class);
	}

	private AdminAccountInitializer initializer(BootstrapAdmin admin) {
		IdentityProperties properties = new IdentityProperties("nearby://verify-email", "nearby://reset-password",
				IdentityParametersFixture.OTP, admin);
		return new AdminAccountInitializer(users, userRoles, PasswordPolicyFixture.standard(), passwordEncoder,
				properties, CLOCK);
	}

}

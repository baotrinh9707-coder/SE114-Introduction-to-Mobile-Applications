package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

import vn.edu.uit.nearby.nearby_backend.identity.application.IdentityProperties;
import vn.edu.uit.nearby.nearby_backend.identity.application.IdentityProperties.BootstrapAdmin;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.password.PasswordPolicy;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

/**
 * Admin accounts cannot be registered through the API, so the first one is created from
 * configuration ({@code app.identity.bootstrap-admin}) as SUPER_ADMIN; it must change its
 * password and enrol TOTP at the first login (ch6, FR-AD-01).
 */
@Slf4j
@Component
public class AdminAccountInitializer {

	private final UserRepository users;

	private final UserRoleStore userRoles;

	private final PasswordPolicy passwordPolicy;

	private final PasswordEncoder passwordEncoder;

	private final IdentityProperties properties;

	private final Clock clock;

	public AdminAccountInitializer(UserRepository users, UserRoleStore userRoles, PasswordPolicy passwordPolicy,
			PasswordEncoder passwordEncoder, IdentityProperties properties, Clock clock) {
		this.users = users;
		this.userRoles = userRoles;
		this.passwordPolicy = passwordPolicy;
		this.passwordEncoder = passwordEncoder;
		this.properties = properties;
		this.clock = clock;
	}

	@Transactional
	@EventListener(ApplicationReadyEvent.class)
	public void createBootstrapAdmin() {
		BootstrapAdmin admin = properties.bootstrapAdmin();
		if (admin == null || !admin.isConfigured()) {
			return;
		}
		EmailAddress email = EmailAddress.of(admin.email());
		if (users.existsByEmail(email.value())) {
			return;
		}
		passwordPolicy.validate(admin.password(), email);
		Instant now = clock.instant();
		User created = users.saveAndFlush(
				User.administrator(email, passwordEncoder.encode(admin.password()), admin.displayName(), now));
		userRoles.replace(created.getId(), Set.of(AdminRole.SUPER_ADMIN), created.getId(), now);
		log.info("Created bootstrap admin account {}", email.value());
	}

}

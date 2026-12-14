package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.identity.domain.AccountStatus;
import vn.edu.uit.nearby.nearby_backend.identity.domain.EmailAddress;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;

public record StaffView(UUID id, @Nullable String email, String displayName, List<AdminRole> roles,
		AccountStatus status, boolean totpEnrolled, boolean passwordChangeRequired, Instant createdAt) {

	static StaffView of(User user, Set<AdminRole> roles) {
		return new StaffView(user.getId(), user.emailAddress().map(EmailAddress::value).orElse(null),
				user.getDisplayName(), roles.stream().sorted().toList(), user.getStatus(), user.hasTotp(),
				user.isPasswordChangeRequired(), user.getCreatedAt());
	}

}

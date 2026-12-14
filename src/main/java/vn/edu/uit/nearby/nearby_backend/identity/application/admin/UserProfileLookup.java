package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.UserProfiles;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;

/**
 * Identity's part of User 360 (FR-MD-09).
 */
@Component
class UserProfileLookup implements UserProfiles {

	private final UserRepository users;

	UserProfileLookup(UserRepository users) {
		this.users = users;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<UserProfile> profileOf(UUID userId) {
		return users.findById(userId)
			.map(AdminUserView::of)
			.map(user -> new UserProfile(user.id(), user.displayName(), user.phone(), user.email(), user.role().name(),
					user.status().name(), user.suspendedUntil(), user.deletionRequestedAt(), user.phoneVerified(),
					user.emailVerified(), user.createdAt()));
	}

}

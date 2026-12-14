package vn.edu.uit.nearby.nearby_backend.identity;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * W05 "hồ sơ" (FR-MD-09): the account data a moderator sees in User 360. Moderation
 * audits every read.
 */
public interface UserProfiles {

	/**
	 * @return empty for an unknown id
	 */
	Optional<UserProfile> profileOf(UUID userId);

	/**
	 * @param role USER or ADMIN
	 * @param status PENDING, ACTIVE, SUSPENDED, BANNED, PENDING_DELETION or DELETED
	 */
	record UserProfile(UUID id, String displayName, @Nullable String phone, @Nullable String email, String role,
			String status, @Nullable Instant suspendedUntil, @Nullable Instant deletionRequestedAt,
			boolean phoneVerified, boolean emailVerified, Instant createdAt) {

	}

}

package vn.edu.uit.nearby.nearby_backend.support;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;

/**
 * Bearer headers of an admin-web session (client ADMIN_WEB, TOTP passed) with the given
 * Admin Console roles, for API tests of {@code /api/v1/admin/**} that are not about the
 * sign-in itself.
 */
public final class AdminTokens {

	private AdminTokens() {
	}

	public static String bearer(TokenService tokens, UUID adminId, AdminRole... roles) {
		return SecurityConstants.BEARER_PREFIX + tokens
			.issueAdminAccessToken(adminId, UUID.randomUUID(), Set.of(roles), Instant.now().plus(Duration.ofHours(8)))
			.value();
	}

}

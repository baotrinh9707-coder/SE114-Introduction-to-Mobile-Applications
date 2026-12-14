package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

import vn.edu.uit.nearby.nearby_backend.identity.application.port.AdminSignInState;
import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;

/**
 * Rejects the access tokens of an admin-web session that was ended (logout, role change,
 * disabled account, TOTP reset; plan R17) instead of waiting for their expiry.
 */
@Slf4j
@Component
public class AdminSessionTokenValidator implements OAuth2TokenValidator<Jwt> {

	private static final OAuth2Error SESSION_ENDED = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN,
			"The admin session has ended", null);

	private final AdminSignInState signInState;

	public AdminSessionTokenValidator(AdminSignInState signInState) {
		this.signInState = signInState;
	}

	// Fails open like LockedAccountTokenValidator: while Redis is down an ended session
	// keeps working until its access token expires (at most 15 minutes).
	@Override
	public OAuth2TokenValidatorResult validate(Jwt jwt) {
		String sessionId = jwt.getClaimAsString(SecurityConstants.SESSION_CLAIM);
		boolean isAdminWeb = SecurityConstants.ADMIN_WEB_CLIENT
			.equals(jwt.getClaimAsString(SecurityConstants.CLIENT_CLAIM));
		if (!isAdminWeb || sessionId == null) {
			return OAuth2TokenValidatorResult.success();
		}
		try {
			if (signInState.isSessionRevoked(UUID.fromString(sessionId))) {
				return OAuth2TokenValidatorResult.failure(SESSION_ENDED);
			}
		}
		catch (DataAccessException ex) {
			log.warn("Admin session check skipped, Redis unavailable: {}", ex.getMessage());
		}
		return OAuth2TokenValidatorResult.success();
	}

}

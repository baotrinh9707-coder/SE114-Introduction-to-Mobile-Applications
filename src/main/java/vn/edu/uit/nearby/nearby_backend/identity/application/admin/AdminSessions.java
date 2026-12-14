package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.application.AdminConsoleProperties;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.TokenPair;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.AdminSignInState;
import vn.edu.uit.nearby.nearby_backend.identity.domain.AdminSessionPolicy;
import vn.edu.uit.nearby.nearby_backend.identity.domain.ClientType;
import vn.edu.uit.nearby.nearby_backend.identity.domain.RevokeReason;
import vn.edu.uit.nearby.nearby_backend.identity.domain.StoredRefreshToken;
import vn.edu.uit.nearby.nearby_backend.identity.domain.StoredRefreshToken.RefreshTokenFamily;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.RefreshTokenRepository;
import vn.edu.uit.nearby.nearby_backend.shared.security.AdminRole;
import vn.edu.uit.nearby.nearby_backend.shared.security.JwtProperties;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService.AccessToken;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService.RefreshToken;

/**
 * Admin-web sessions (FR-AD-01: {@code refresh_tokens.client_type} = ADMIN_WEB, 8 h with
 * a 30-minute idle timeout, plan D17). The refresh token of a session expires with the
 * session; ending sessions also stops their access tokens at once.
 */
@Component
public class AdminSessions {

	private final TokenService tokenService;

	private final RefreshTokenRepository refreshTokens;

	private final AdminSignInState signInState;

	private final AdminSessionPolicy policy;

	private final JwtProperties jwtProperties;

	private final Clock clock;

	public AdminSessions(TokenService tokenService, RefreshTokenRepository refreshTokens, AdminSignInState signInState,
			AdminConsoleProperties properties, JwtProperties jwtProperties, Clock clock) {
		this.tokenService = tokenService;
		this.refreshTokens = refreshTokens;
		this.signInState = signInState;
		this.policy = new AdminSessionPolicy(properties.idleTimeout(), properties.sessionMaxDuration());
		this.jwtProperties = jwtProperties;
		this.clock = clock;
	}

	public TokenPair start(UUID adminId, Set<AdminRole> roles) {
		Instant now = clock.instant();
		return issue(RefreshTokenFamily.startFor(adminId), roles, now, now);
	}

	/**
	 * @param startedAt the login of the session, which bounds every token it gets
	 */
	public TokenPair rotate(RefreshTokenFamily family, Set<AdminRole> roles, Instant startedAt) {
		return issue(family, roles, startedAt, clock.instant());
	}

	public boolean isActive(StoredRefreshToken presented, Instant startedAt) {
		return policy.isActiveAt(startedAt, presented.getCreatedAt(), clock.instant());
	}

	public void end(UUID sessionId, RevokeReason reason) {
		refreshTokens.revokeFamily(sessionId, clock.instant(), reason);
		signInState.markSessionRevoked(sessionId);
	}

	/**
	 * Ends every admin-web session of the account, for example after its roles changed
	 * (plan R17).
	 */
	public void endAll(UUID adminId, RevokeReason reason) {
		refreshTokens.activeFamiliesOf(adminId, ClientType.ADMIN_WEB).forEach(signInState::markSessionRevoked);
		refreshTokens.revokeAllOfUserAndClient(adminId, ClientType.ADMIN_WEB, clock.instant(), reason);
	}

	private TokenPair issue(RefreshTokenFamily family, Set<AdminRole> roles, Instant startedAt, Instant now) {
		Instant sessionEnd = policy.endOf(startedAt);
		AccessToken accessToken = tokenService.issueAdminAccessToken(family.userId(), family.familyId(), roles,
				policy.accessTokenExpiry(startedAt, now, jwtProperties.accessTokenTtl()));
		RefreshToken refreshToken = tokenService.issueRefreshToken();
		refreshTokens.save(StoredRefreshToken.issueForAdminWeb(family, refreshToken.hash(), sessionEnd, now));
		return new TokenPair(accessToken.value(), accessToken.expiresAt(), refreshToken.value(), sessionEnd);
	}

}

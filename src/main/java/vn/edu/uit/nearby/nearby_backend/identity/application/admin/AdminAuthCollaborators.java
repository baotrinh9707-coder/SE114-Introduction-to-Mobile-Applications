package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.identity.application.auth.AccountAccessPolicy;
import vn.edu.uit.nearby.nearby_backend.identity.application.auth.LoginAttemptGuard;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.AdminSignInState;
import vn.edu.uit.nearby.nearby_backend.identity.application.port.OneTimeTokenStore;
import vn.edu.uit.nearby.nearby_backend.identity.domain.password.PasswordPolicy;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.RefreshTokenRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRepository;
import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.UserRoleStore;
import vn.edu.uit.nearby.nearby_backend.shared.ratelimit.RateLimiter;

/**
 * The account, credential and token stores the admin sign-in shares with the Android
 * sign-in, grouped so {@link AdminAuthService} keeps a short constructor.
 */
@Component
public record AdminAuthCollaborators(UserRepository users, UserRoleStore userRoles,
		RefreshTokenRepository refreshTokens, LoginAttemptGuard loginAttempts, AccountAccessPolicy accessPolicy,
		PasswordEncoder passwordEncoder, PasswordPolicy passwordPolicy, OneTimeTokenStore stepTokens,
		AdminSignInState signInState, RateLimiter rateLimiter) {

}

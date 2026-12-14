package vn.edu.uit.nearby.nearby_backend.shared.security;

import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;

/**
 * "Signed in" for every user endpoint: an authenticated caller whose token is not an
 * appeal token. An appeal token (moderation plan D4) only opens the sanction it names, so
 * a SUSPENDED or BANNED account still "không đăng nhập được" anywhere else (access
 * matrix, FR-ID-19).
 */
public final class SignedInAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

	static final String APPEAL_AUTHORITY = SecurityConstants.AUTHORITY_PREFIX + Roles.APPEAL;

	private static final SignedInAuthorizationManager INSTANCE = new SignedInAuthorizationManager();

	private SignedInAuthorizationManager() {
	}

	public static SignedInAuthorizationManager fullSession() {
		return INSTANCE;
	}

	@Override
	public AuthorizationResult authorize(Supplier<? extends @Nullable Authentication> authentication,
			RequestAuthorizationContext context) {
		Authentication caller = authentication.get();
		boolean signedIn = caller != null && caller.isAuthenticated()
				&& !(caller instanceof AnonymousAuthenticationToken)
				&& caller.getAuthorities()
					.stream()
					.noneMatch(authority -> APPEAL_AUTHORITY.equals(authority.getAuthority()));
		return new AuthorizationDecision(signedIn);
	}

}

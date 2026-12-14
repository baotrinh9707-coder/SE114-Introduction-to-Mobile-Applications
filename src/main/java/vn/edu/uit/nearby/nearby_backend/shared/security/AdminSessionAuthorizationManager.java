package vn.edu.uit.nearby.nearby_backend.shared.security;

import java.util.List;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;

/**
 * Guards {@code /api/v1/admin/**} (NFR-30: "Endpoint quản trị không có phiên TOTP trả
 * 401/403"; plan A3): the caller must come from an allowed network (D18) and, outside
 * {@code /admin/auth/**}, hold an admin-web session, a token with role ADMIN, client
 * ADMIN_WEB and {@code mfa = true}. An ADMIN token from the Android login is refused with
 * {@link AdminSessionDecision}, which the error handler turns into 403
 * {@code ADMIN_SESSION_REQUIRED}; a user token gets the plain 403 {@code ACCESS_DENIED}.
 * The permission of each endpoint is then checked by its {@code @PreAuthorize}.
 */
public final class AdminSessionAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

	private static final String ADMIN_AUTHORITY = SecurityConstants.AUTHORITY_PREFIX + "ADMIN";

	private final List<IpAddressMatcher> allowedNetworks;

	private final boolean requiresSession;

	private AdminSessionAuthorizationManager(List<String> allowedCidrs, boolean requiresSession) {
		this.allowedNetworks = allowedCidrs.stream()
			.map(String::trim)
			.filter(cidr -> !cidr.isEmpty())
			.map(IpAddressMatcher::new)
			.toList();
		this.requiresSession = requiresSession;
	}

	/**
	 * For the admin endpoints that need a signed-in admin-web session.
	 */
	public static AdminSessionAuthorizationManager adminSession(List<String> allowedCidrs) {
		return new AdminSessionAuthorizationManager(allowedCidrs, true);
	}

	/**
	 * For {@code /admin/auth/**}: login, enrollment and refresh happen before a session
	 * exists, so only the network is checked.
	 */
	public static AdminSessionAuthorizationManager networkOnly(List<String> allowedCidrs) {
		return new AdminSessionAuthorizationManager(allowedCidrs, false);
	}

	@Override
	public AuthorizationResult authorize(Supplier<? extends @Nullable Authentication> authentication,
			RequestAuthorizationContext context) {
		if (!isAllowedNetwork(context.getRequest())) {
			return new AuthorizationDecision(false);
		}
		if (!requiresSession) {
			return new AuthorizationDecision(true);
		}
		Authentication current = authentication.get();
		if (!(current instanceof JwtAuthenticationToken token) || !hasAdminRole(token)) {
			return new AuthorizationDecision(false);
		}
		return isAdminWebSession(token.getToken()) ? new AuthorizationDecision(true) : new AdminSessionDecision();
	}

	private boolean isAllowedNetwork(HttpServletRequest request) {
		return allowedNetworks.isEmpty()
				|| allowedNetworks.stream().anyMatch(network -> network.matches(request.getRemoteAddr()));
	}

	private static boolean hasAdminRole(JwtAuthenticationToken token) {
		return token.getAuthorities().stream().anyMatch(authority -> ADMIN_AUTHORITY.equals(authority.getAuthority()));
	}

	private static boolean isAdminWebSession(Jwt jwt) {
		return SecurityConstants.ADMIN_WEB_CLIENT.equals(jwt.getClaimAsString(SecurityConstants.CLIENT_CLAIM))
				&& Boolean.TRUE.equals(jwt.getClaimAsBoolean(SecurityConstants.MFA_CLAIM));
	}

	/**
	 * Denial of an ADMIN token that is not an admin-web session with TOTP.
	 */
	public static final class AdminSessionDecision extends AuthorizationDecision {

		AdminSessionDecision() {
			super(false);
		}

	}

}

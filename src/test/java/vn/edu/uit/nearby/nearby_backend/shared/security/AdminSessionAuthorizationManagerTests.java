package vn.edu.uit.nearby.nearby_backend.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import vn.edu.uit.nearby.nearby_backend.shared.security.AdminSessionAuthorizationManager.AdminSessionDecision;

/**
 * NFR-30: admin endpoints need an admin-web session with TOTP; optional IP allowlist
 * (plan D18).
 */
class AdminSessionAuthorizationManagerTests {

	@Test
	@DisplayName("NFR-30: an ADMIN_WEB token with mfa passes; one without is an AdminSessionDecision")
	void requiresAdminWebSession() {
		AdminSessionAuthorizationManager manager = AdminSessionAuthorizationManager.adminSession(List.of());

		assertThat(decide(manager, token(Map.of("client", "ADMIN_WEB", "mfa", true)), "10.0.0.1").isGranted()).isTrue();
		assertThat(decide(manager, token(Map.of("client", "ANDROID")), "10.0.0.1"))
			.isInstanceOf(AdminSessionDecision.class);
		assertThat(decide(manager, null, "10.0.0.1").isGranted()).isFalse();
	}

	@Test
	@DisplayName("D18: with an allowlist, other addresses are refused, also on the sign-in endpoints")
	void allowlist() {
		List<String> allowed = List.of("192.168.1.0/24", " ");
		AdminSessionAuthorizationManager session = AdminSessionAuthorizationManager.adminSession(allowed);
		AdminSessionAuthorizationManager signIn = AdminSessionAuthorizationManager.networkOnly(allowed);
		JwtAuthenticationToken admin = token(Map.of("client", "ADMIN_WEB", "mfa", true));

		assertThat(decide(session, admin, "192.168.1.20").isGranted()).isTrue();
		assertThat(decide(session, admin, "10.0.0.1").isGranted()).isFalse();
		assertThat(decide(signIn, null, "192.168.1.20").isGranted()).isTrue();
		assertThat(decide(signIn, null, "10.0.0.1").isGranted()).isFalse();
	}

	private static AuthorizationResult decide(AdminSessionAuthorizationManager manager, JwtAuthenticationToken token,
			String ip) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr(ip);
		return manager.authorize(() -> token, new RequestAuthorizationContext(request));
	}

	private static JwtAuthenticationToken token(Map<String, Object> claims) {
		Jwt jwt = Jwt.withTokenValue("t")
			.header("alg", "HS256")
			.subject("admin")
			.issuedAt(Instant.now())
			.claims(map -> map.putAll(claims))
			.build();
		return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
	}

}

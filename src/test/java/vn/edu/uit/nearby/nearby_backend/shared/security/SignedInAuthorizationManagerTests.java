package vn.edu.uit.nearby.nearby_backend.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;

/**
 * Moderation plan D4 / access matrix: "Người dùng SUSPENDED/BANNED – không đăng nhập
 * được" except for A36, so an appeal token is not a signed-in session.
 */
class SignedInAuthorizationManagerTests {

	private final TokenService tokens = JwtFixture.tokenService(JwtFixture.PROPERTIES, Clock.systemUTC());

	private boolean allows(Authentication authentication) {
		return SignedInAuthorizationManager.fullSession().authorize(() -> authentication, null).isGranted();
	}

	private Authentication authenticated(String token) {
		return JwtFixture.authenticationConverter().convert(JwtFixture.decoder().decode(token));
	}

	@Test
	@DisplayName("a USER token is a session; an APPEAL token, an anonymous caller and nobody are not")
	void decides() {
		UUID userId = UUID.randomUUID();

		assertThat(allows(authenticated(tokens.issueAccessToken(userId, Roles.USER).value()))).isTrue();
		assertThat(allows(authenticated(tokens.issueAppealToken(userId, UUID.randomUUID()).value()))).isFalse();
		assertThat(allows(new AnonymousAuthenticationToken("key", "anonymous",
				AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"))))
			.isFalse();
		assertThat(allows(null)).isFalse();
	}

}

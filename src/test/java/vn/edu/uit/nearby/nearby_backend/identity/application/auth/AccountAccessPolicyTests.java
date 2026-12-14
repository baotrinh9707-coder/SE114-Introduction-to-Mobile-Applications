package vn.edu.uit.nearby.nearby_backend.identity.application.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static vn.edu.uit.nearby.nearby_backend.identity.domain.UserFixtures.NOW;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.oauth2.jwt.Jwt;

import vn.edu.uit.nearby.nearby_backend.identity.SanctionDetails;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionDetails.ActiveSanction;
import vn.edu.uit.nearby.nearby_backend.identity.application.admin.AdminAuditService;
import vn.edu.uit.nearby.nearby_backend.identity.domain.User;
import vn.edu.uit.nearby.nearby_backend.identity.domain.UserFixtures;
import vn.edu.uit.nearby.nearby_backend.shared.constant.Roles;
import vn.edu.uit.nearby.nearby_backend.shared.constant.SecurityConstants;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.security.JwtFixture;
import vn.edu.uit.nearby.nearby_backend.shared.security.TokenService;

/**
 * Moderation plan D4: a sanctioned account's sign-in refusal names the sanction and,
 * while the appeal window is open, carries a 30-minute appeal token for that sanction
 * only.
 */
class AccountAccessPolicyTests {

	private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

	private final TokenService tokens = JwtFixture.tokenService(JwtFixture.PROPERTIES, clock);

	private final SanctionDetails sanctions = mock(SanctionDetails.class);

	private final AccountAccessPolicy policy = new AccountAccessPolicy(mock(AdminAuditService.class),
			List.of(sanctions), tokens, mock(ApplicationEventPublisher.class), clock);

	private OperationNotAllowedException refusal(User user) {
		return catchThrowableOfType(OperationNotAllowedException.class, () -> policy.ensureNotSanctioned(user));
	}

	@Test
	@DisplayName("open window: sanctionId, reason, appealDeadline and an APPEAL token for that sanction, 30 min")
	void issuesAppealToken() {
		User user = UserFixtures.suspendedUntil(NOW.plus(Duration.ofDays(7)));
		UUID sanctionId = UUID.randomUUID();
		when(sanctions.activeAccountSanctionOf(user.getId()))
			.thenReturn(Optional.of(new ActiveSanction(sanctionId, "Lừa đảo", NOW.plus(Duration.ofDays(14)))));

		OperationNotAllowedException error = refusal(user);

		assertThat(error.getCode()).isEqualTo("ACCOUNT_SUSPENDED");
		assertThat(error.getProperties()).containsEntry("sanctionId", sanctionId)
			.containsEntry("reason", "Lừa đảo")
			.containsEntry("appealTokenExpiresAt", NOW.plus(SecurityConstants.APPEAL_TOKEN_TTL));
		Jwt token = JwtFixture.tokenDecoderAt(clock).decode((String) error.getProperties().get("appealToken"));
		assertThat(token.getSubject()).isEqualTo(user.getId().toString());
		assertThat(token.getClaimAsStringList(SecurityConstants.ROLES_CLAIM)).containsExactly(Roles.APPEAL);
		assertThat(token.getClaimAsString(SecurityConstants.APPEAL_SANCTION_CLAIM)).isEqualTo(sanctionId.toString());
	}

	@Test
	@DisplayName("closed window (exactly at the deadline): the deadline is named, no token")
	void noTokenAfterDeadline() {
		User user = UserFixtures.suspendedUntil(NOW.plus(Duration.ofDays(7)));
		when(sanctions.activeAccountSanctionOf(user.getId()))
			.thenReturn(Optional.of(new ActiveSanction(UUID.randomUUID(), "Spam", NOW)));

		OperationNotAllowedException error = refusal(user);

		assertThat(error.getProperties()).containsKey("appealDeadline").doesNotContainKey("appealToken");
	}

}

package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.MODERATOR;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.OTHER_MODERATOR;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.TARGET_USER;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.sanction;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.suspension;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.warning;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("Sanction: FR-MD-05, UC-AD-04, sanction rows of tab:sm-moderation")
class SanctionTests {

	@Nested
	@DisplayName("issue")
	class Issue {

		@ParameterizedTest(name = "SUSPENSION {0} d ends starts_at + {0} d")
		@ValueSource(ints = { 1, 7, 30 })
		void suspensionEndsAfterItsDays(int days) {
			Sanction sanction = suspension(days);

			assertThat(sanction.getStatus()).isEqualTo(SanctionStatus.ACTIVE);
			assertThat(sanction.getStartsAt()).isEqualTo(NOW);
			assertThat(sanction.getDurationDays()).isEqualTo((short) days);
			assertThat(sanction.getEndsAt()).isEqualTo(NOW.plus(Duration.ofDays(days)));
			assertThat(sanction.getType().restrictsAccount()).isTrue();
		}

		@Test
		@DisplayName("WARNING and PERMANENT_BAN have no end and no duration")
		void warningAndBanHaveNoEnd() {
			for (Sanction sanction : new Sanction[] { warning(), sanction(SanctionType.PERMANENT_BAN, null) }) {
				assertThat(sanction.getEndsAt()).isNull();
				assertThat(sanction.getDurationDays()).isNull();
			}
			assertThat(SanctionType.WARNING.restrictsAccount()).isFalse();
			assertThat(SanctionType.PERMANENT_BAN.restrictsAccount()).isTrue();
		}

		@Test
		@DisplayName("keeps the reason, the report and the issuer")
		void keepsDecisionData() {
			UUID report = UUID.randomUUID();

			Sanction sanction = Sanction
				.issue(new NewSanction(TARGET_USER, SanctionType.WARNING, null, " Spam ", report, MODERATOR), NOW);

			assertThat(sanction.getReason()).isEqualTo("Spam");
			assertThat(sanction.getReportId()).isEqualTo(report);
			assertThat(sanction.getIssuedBy()).isEqualTo(MODERATOR);
			assertThat(sanction.getUserId()).isEqualTo(TARGET_USER);
		}

		@Test
		@DisplayName("a moderator sanctioning themself is 403 ADMIN_TARGET_FORBIDDEN (BR-15)")
		void selfSanctionIsRefused() {
			assertThatThrownBy(() -> Sanction
				.issue(new NewSanction(MODERATOR, SanctionType.WARNING, null, "r", null, MODERATOR), NOW))
				.isInstanceOf(OperationNotAllowedException.class)
				.hasFieldOrPropertyWithValue("code", "ADMIN_TARGET_FORBIDDEN");
		}

		@Test
		@DisplayName("a missing reason is 422 REASON_REQUIRED (plan D10)")
		void reasonRequired() {
			assertThatThrownBy(() -> Sanction
				.issue(new NewSanction(TARGET_USER, SanctionType.WARNING, null, null, null, MODERATOR), NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
		}

		@Test
		@DisplayName("SUSPENSION needs 1, 7 or 30 days; other types take none (400 durationDays)")
		void durationRules() {
			assertThatThrownBy(() -> suspension(3)).isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> sanction(SanctionType.SUSPENSION, null))
				.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> sanction(SanctionType.WARNING, 7)).isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> sanction(SanctionType.PERMANENT_BAN, 30))
				.isInstanceOf(InvalidRequestException.class);
		}

	}

	@Nested
	@DisplayName("expiry and lift")
	class Lifecycle {

		@Test
		@DisplayName("a 7-day suspension expires at ends_at exactly, not one second before, and only once")
		void expiresAtEndsAt() {
			Sanction sanction = suspension(7);
			java.time.Instant end = NOW.plus(Duration.ofDays(7));

			assertThat(sanction.expireIfDue(end.minusSeconds(1))).isFalse();
			assertThat(sanction.isDueToExpireAt(end)).isTrue();
			assertThat(sanction.expireIfDue(end)).isTrue();
			assertThat(sanction.getStatus()).isEqualTo(SanctionStatus.EXPIRED);
			assertThat(sanction.expireIfDue(end.plusSeconds(1))).isFalse();
		}

		@Test
		@DisplayName("a WARNING or a ban never expires")
		void warningNeverExpires() {
			assertThat(warning().expireIfDue(NOW.plus(Duration.ofDays(3650)))).isFalse();
			assertThat(sanction(SanctionType.PERMANENT_BAN, null).isDueToExpireAt(NOW.plus(Duration.ofDays(3650))))
				.isFalse();
		}

		@Test
		@DisplayName("a moderator lifts an ACTIVE sanction with a reason; lifting twice is 409 SANCTION_STATUS_CONFLICT")
		void liftOnce() {
			Sanction sanction = suspension(30);

			sanction.lift(OTHER_MODERATOR, "Mistake", NOW.plusSeconds(10));

			assertThat(sanction.getStatus()).isEqualTo(SanctionStatus.LIFTED);
			assertThat(sanction.getLiftedBy()).isEqualTo(OTHER_MODERATOR);
			assertThat(sanction.getLiftReason()).isEqualTo("Mistake");
			assertThat(sanction.getLiftedAt()).isEqualTo(NOW.plusSeconds(10));
			assertThat(sanction.isDueToExpireAt(NOW.plus(Duration.ofDays(31)))).isFalse();
			assertThatThrownBy(() -> sanction.lift(OTHER_MODERATOR, "Again", NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "SANCTION_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("an EXPIRED suspension cannot be lifted; a lift needs a reason")
		void liftRules() {
			Sanction expired = suspension(1);
			expired.expireIfDue(NOW.plus(Duration.ofDays(1)));

			assertThatThrownBy(() -> expired.lift(MODERATOR, "r", NOW)).isInstanceOf(ConflictException.class);
			assertThatThrownBy(() -> suspension(1).lift(MODERATOR, "", NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
		}

		@Test
		@DisplayName("another user's sanction is 404 SANCTION_NOT_FOUND (FR-ID-18)")
		void ownedByTheSanctionedUser() {
			Sanction sanction = warning();

			sanction.requireOwnedBy(TARGET_USER);
			assertThatThrownBy(() -> sanction.requireOwnedBy(MODERATOR)).isInstanceOf(ResourceNotFoundException.class)
				.hasFieldOrPropertyWithValue("code", "SANCTION_NOT_FOUND");
		}

	}

}

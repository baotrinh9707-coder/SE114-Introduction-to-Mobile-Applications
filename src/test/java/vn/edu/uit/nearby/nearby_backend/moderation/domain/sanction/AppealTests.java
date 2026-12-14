package vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.MODERATOR;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.OTHER_MODERATOR;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.TARGET_USER;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.suspension;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.warning;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.Appeal.AppealDecision;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealRules.AppealRequest;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("Appeal: FR-MD-06, UC-SP-04, UC-AD-05, appeal.window_days = 14")
class AppealTests {

	private static final Duration FOURTEEN_DAYS = Duration.ofDays(14);

	private final AppealRules rules = new AppealRules(FOURTEEN_DAYS);

	private final AppealRequest request = new AppealRequest(TARGET_USER, "I did not do this");

	@Nested
	@DisplayName("submit (UC-SP-04)")
	class Submit {

		@Test
		@DisplayName("an appeal at 14 d - 1 s is SUBMITTED")
		void justInsideTheWindow() {
			Sanction sanction = suspension(30);

			Appeal appeal = rules.submit(sanction, request, NOW.plus(FOURTEEN_DAYS).minusSeconds(1));

			assertThat(appeal.getStatus()).isEqualTo(AppealStatus.SUBMITTED);
			assertThat(appeal.getSanctionId()).isEqualTo(sanction.getId());
			assertThat(appeal.getUserId()).isEqualTo(TARGET_USER);
			assertThat(appeal.getStatement()).isEqualTo("I did not do this");
		}

		@Test
		@DisplayName("an appeal at exactly 14 d is accepted; at 14 d + 1 s it is 409 APPEAL_WINDOW_CLOSED")
		void windowBoundary() {
			Sanction sanction = warning();
			Instant closesAt = NOW.plus(FOURTEEN_DAYS);

			assertThatCode(() -> rules.submit(sanction, request, closesAt)).doesNotThrowAnyException();
			assertThatThrownBy(() -> rules.submit(sanction, request, closesAt.plusSeconds(1)))
				.isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "APPEAL_WINDOW_CLOSED");
			assertThat(sanction.appealWindow(FOURTEEN_DAYS).closesAt()).isEqualTo(closesAt);
		}

		@Test
		@DisplayName("a second appeal is 409 APPEAL_EXISTS")
		void secondAppealIsRefused() {
			Appeal first = rules.submit(warning(), request, NOW);

			assertThatCode(() -> rules.requireNoEarlierAppeal(Optional.empty())).doesNotThrowAnyException();
			assertThatThrownBy(() -> rules.requireNoEarlierAppeal(Optional.of(first)))
				.isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "APPEAL_EXISTS");
		}

		@Test
		@DisplayName("another user's sanction is 404; a lifted one is 409 SANCTION_STATUS_CONFLICT")
		void onlyOwnActiveSanction() {
			Sanction lifted = warning();
			lifted.lift(OTHER_MODERATOR, "Mistake", NOW);

			assertThatThrownBy(() -> rules.submit(warning(), new AppealRequest(MODERATOR, "x"), NOW))
				.isInstanceOf(ResourceNotFoundException.class);
			assertThatThrownBy(() -> rules.submit(lifted, request, NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "SANCTION_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("the statement is required and at most 1000 characters")
		void statementRules() {
			Sanction sanction = warning();

			assertThat(rules.submit(sanction, new AppealRequest(TARGET_USER, "x".repeat(1000)), NOW).getStatement())
				.hasSize(1000);
			assertThatThrownBy(() -> rules.submit(sanction, new AppealRequest(TARGET_USER, "x".repeat(1001)), NOW))
				.isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> rules.submit(sanction, new AppealRequest(TARGET_USER, " "), NOW))
				.isInstanceOf(InvalidRequestException.class);
		}

	}

	@Nested
	@DisplayName("review (UC-AD-05)")
	class Review {

		@Test
		@DisplayName("the moderator who issued the sanction cannot claim or decide its appeal: 403 "
				+ "SAME_OPERATOR_FORBIDDEN")
		void issuerCannotReview() {
			Sanction sanction = suspension(7);
			Appeal appeal = rules.submit(sanction, request, NOW);

			assertThatThrownBy(() -> appeal.claim(MODERATOR, sanction, NOW))
				.isInstanceOf(OperationNotAllowedException.class)
				.hasFieldOrPropertyWithValue("code", "SAME_OPERATOR_FORBIDDEN");
			appeal.claim(OTHER_MODERATOR, sanction, NOW);
			assertThatThrownBy(() -> appeal.decide(new AppealDecision(MODERATOR, AppealOutcome.SANCTION_LIFTED, "ok"),
					sanction, NOW))
				.isInstanceOf(OperationNotAllowedException.class)
				.hasFieldOrPropertyWithValue("code", "SAME_OPERATOR_FORBIDDEN");
		}

		@Test
		@DisplayName("SANCTION_LIFTED lifts the sanction with the reviewer and note")
		void liftAppeal() {
			Sanction sanction = suspension(7);
			Appeal appeal = rules.submit(sanction, request, NOW);
			appeal.claim(OTHER_MODERATOR, sanction, NOW);

			appeal.decide(new AppealDecision(OTHER_MODERATOR, AppealOutcome.SANCTION_LIFTED, "Evidence was wrong"),
					sanction, NOW.plusSeconds(5));

			assertThat(appeal.getStatus()).isEqualTo(AppealStatus.SANCTION_LIFTED);
			assertThat(appeal.getReviewedBy()).isEqualTo(OTHER_MODERATOR);
			assertThat(appeal.getDecisionNote()).isEqualTo("Evidence was wrong");
			assertThat(appeal.getDecidedAt()).isEqualTo(NOW.plusSeconds(5));
			assertThat(sanction.getStatus()).isEqualTo(SanctionStatus.LIFTED);
			assertThat(sanction.getLiftedBy()).isEqualTo(OTHER_MODERATOR);
		}

		@Test
		@DisplayName("SANCTION_UPHELD keeps the sanction ACTIVE")
		void upholdAppeal() {
			Sanction sanction = suspension(7);
			Appeal appeal = rules.submit(sanction, request, NOW);
			appeal.claim(OTHER_MODERATOR, sanction, NOW);

			appeal.decide(new AppealDecision(OTHER_MODERATOR, AppealOutcome.SANCTION_UPHELD, "Confirmed"), sanction,
					NOW);

			assertThat(appeal.getStatus()).isEqualTo(AppealStatus.SANCTION_UPHELD);
			assertThat(sanction.getStatus()).isEqualTo(SanctionStatus.ACTIVE);
		}

		@Test
		@DisplayName("claim twice or decide before the claim is 409 APPEAL_STATUS_CONFLICT; a note is required")
		void statusAndNoteRules() {
			Sanction sanction = warning();
			Appeal appeal = rules.submit(sanction, request, NOW);
			AppealDecision decision = new AppealDecision(OTHER_MODERATOR, AppealOutcome.SANCTION_UPHELD, "n");

			assertThatThrownBy(() -> appeal.decide(decision, sanction, NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "APPEAL_STATUS_CONFLICT");
			appeal.claim(OTHER_MODERATOR, sanction, NOW);
			assertThatThrownBy(() -> appeal.claim(OTHER_MODERATOR, sanction, NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "APPEAL_STATUS_CONFLICT");
			assertThatThrownBy(() -> appeal
				.decide(new AppealDecision(OTHER_MODERATOR, AppealOutcome.SANCTION_UPHELD, null), sanction, NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
		}

		@Test
		@DisplayName("an appeal is decided against its own sanction only; a stale version is 409 VERSION_CONFLICT")
		void guards() {
			Sanction sanction = warning();
			Appeal appeal = rules.submit(sanction, request, NOW);

			assertThatThrownBy(() -> appeal.claim(OTHER_MODERATOR, warning(), NOW))
				.isInstanceOf(IllegalArgumentException.class);
			appeal.requireVersion(0);
			assertThatThrownBy(() -> appeal.requireVersion(2)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "VERSION_CONFLICT");
		}

	}

}

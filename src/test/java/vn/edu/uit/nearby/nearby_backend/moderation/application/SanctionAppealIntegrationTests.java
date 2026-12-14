package vn.edu.uit.nearby.nearby_backend.moderation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import vn.edu.uit.nearby.nearby_backend.identity.SanctionDetails;
import vn.edu.uit.nearby.nearby_backend.identity.SanctionDetails.ActiveSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.application.AppealService.AppealDetail;
import vn.edu.uit.nearby.nearby_backend.moderation.application.AppealService.AppealView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.SanctionService.SanctionView;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealOutcome;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.AppealStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.NewSanction;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionStatus;
import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

/**
 * UC-AD-04 (FR-MD-05), UC-SP-04 and UC-AD-05 (FR-MD-06) against PostgreSQL with identity
 * applying the account effect (plan D1, R8–R10, R23).
 */
@IntegrationTest
class SanctionAppealIntegrationTests extends ModerationTestSupport {

	@Autowired
	SanctionService sanctions;

	@Autowired
	AppealService appeals;

	@Autowired
	ModerationJobs jobs;

	@Autowired
	SanctionDetails sanctionDetails;

	private SanctionView suspend(UUID userId, int days) {
		return sanctions.issue(new NewSanction(userId, SanctionType.SUSPENSION, days, "Lừa đảo", null, moderator));
	}

	@Nested
	@DisplayName("UC-AD-04: issuing and lifting (FR-MD-05)")
	class Issuing {

		@Test
		@DisplayName("plan R8: a WARNING changes nothing on the account and writes USER_WARNED")
		void warns() {
			UUID userId = user();

			SanctionView warning = sanctions
				.issue(new NewSanction(userId, SanctionType.WARNING, null, "Ngôn từ thô tục", null, moderator));

			assertThat(warning.status()).isEqualTo(SanctionStatus.ACTIVE);
			assertThat(warning.endsAt()).isNull();
			assertThat(accountStatus(userId)).isEqualTo("ACTIVE");
			assertThat(auditRows("USER_WARNED", userId)).isOne();
		}

		@Test
		@DisplayName("SUSPENSION 7 days: the account is SUSPENDED until starts_at + 7 d (BR-14)")
		void suspends() {
			UUID userId = user();

			SanctionView suspension = suspend(userId, 7);

			assertThat(suspension.endsAt()).isEqualTo(suspension.startsAt().plus(Duration.ofDays(7)));
			assertThat(accountStatus(userId)).isEqualTo("SUSPENDED");
			assertThat(auditRows("USER_SUSPENDED", userId)).isOne();
		}

		@Test
		@DisplayName("plan R8: a second ACTIVE suspension or ban is 409 SANCTION_ALREADY_ACTIVE")
		void refusesSecondAccountSanction() {
			UUID userId = user();
			suspend(userId, 1);

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> sanctions
				.issue(new NewSanction(userId, SanctionType.PERMANENT_BAN, null, "Tái phạm", null, moderator)));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.SANCTION_ALREADY_ACTIVE);
		}

		@Test
		@DisplayName("BR-15: a staff account cannot be sanctioned (403 ADMIN_TARGET_FORBIDDEN)")
		void refusesStaff() {
			UUID staff = admin();

			BusinessException error = catchThrowableOfType(BusinessException.class, () -> suspend(staff, 7));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.ADMIN_TARGET_FORBIDDEN);
		}

		@Test
		@DisplayName("tab:sm-moderation ACTIVE → LIFTED restores the account; lifting twice is 409")
		void lifts() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 30);

			SanctionView lifted = sanctions.lift(otherModerator, suspension.id(), "Nhầm người");

			assertThat(lifted.status()).isEqualTo(SanctionStatus.LIFTED);
			assertThat(accountStatus(userId)).isEqualTo("ACTIVE");
			BusinessException again = catchThrowableOfType(BusinessException.class,
					() -> sanctions.lift(otherModerator, suspension.id(), "Lần hai"));
			assertThat(again.getCode()).isEqualTo(ErrorCodes.SANCTION_STATUS_CONFLICT);
		}

		@Test
		@DisplayName("plan R10: the job turns a suspension past ends_at into EXPIRED, once")
		void expires() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 1);
			Instant later = suspension.endsAt().plusSeconds(1);

			jobs.expireSanctionsAt(later);
			jobs.expireSanctionsAt(later);

			assertThat(sanctions.ofUser(userId, suspension.id()).status()).isEqualTo(SanctionStatus.EXPIRED);
		}

		@Test
		@DisplayName("D4: the sign-in refusal names the sanction, its reason and the appeal deadline")
		void describesTheSanctionAtSignIn() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 7);

			ActiveSanction active = sanctionDetails.activeAccountSanctionOf(userId).orElseThrow();

			assertThat(active.sanctionId()).isEqualTo(suspension.id());
			assertThat(active.reason()).isEqualTo("Lừa đảo");
			assertThat(active.appealDeadline()).isEqualTo(suspension.startsAt().plus(Duration.ofDays(14)));
		}

		@Test
		@DisplayName("FR-ID-18: another user's sanction is 404 SANCTION_NOT_FOUND")
		void hidesOthersSanctions() {
			SanctionView suspension = suspend(user(), 7);

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> sanctions.ofUser(user(), suspension.id()));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.SANCTION_NOT_FOUND);
		}

	}

	@Nested
	@DisplayName("UC-SP-04 / UC-AD-05: appeals (FR-MD-06)")
	class Appeals {

		@Test
		@DisplayName("main flow: an appeal lifted by another moderator restores the account")
		void liftsOnAppeal() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 30);
			AppealView appeal = appeals.submit(userId, suspension.id(), "Tôi không lừa đảo");
			long version = appeals.claim(otherModerator, appeal.id(), appeal.version()).appeal().version();

			AppealDetail decided = appeals.decide(otherModerator, appeal.id(), version, AppealOutcome.SANCTION_LIFTED,
					"Đủ bằng chứng");

			assertThat(decided.appeal().status()).isEqualTo(AppealStatus.SANCTION_LIFTED);
			assertThat(decided.sanction().status()).isEqualTo(SanctionStatus.LIFTED);
			assertThat(accountStatus(userId)).isEqualTo("ACTIVE");
			assertThat(auditRows("APPEAL_DECIDED", appeal.id())).isOne();
		}

		@Test
		@DisplayName("upheld: the sanction and the account stay as they are")
		void upholds() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 7);
			AppealView appeal = appeals.submit(userId, suspension.id(), "Xin xem lại");
			long version = appeals.claim(otherModerator, appeal.id(), appeal.version()).appeal().version();

			appeals.decide(otherModerator, appeal.id(), version, AppealOutcome.SANCTION_UPHELD, "Giữ nguyên");

			assertThat(accountStatus(userId)).isEqualTo("SUSPENDED");
		}

		@Test
		@DisplayName("one appeal per sanction: the second is 409 APPEAL_EXISTS")
		void refusesSecondAppeal() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 7);
			appeals.submit(userId, suspension.id(), "Lần một");

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> appeals.submit(userId, suspension.id(), "Lần hai"));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.APPEAL_EXISTS);
		}

		@Test
		@DisplayName("the moderator who issued the sanction cannot review the appeal (403 SAME_OPERATOR_FORBIDDEN)")
		void refusesIssuerAsReviewer() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 7);
			AppealView appeal = appeals.submit(userId, suspension.id(), "Xin xem lại");

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> appeals.claim(moderator, appeal.id(), appeal.version()));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.SAME_OPERATOR_FORBIDDEN);
		}

		@Test
		@DisplayName("R23: a lifted sanction cannot be appealed (409 SANCTION_STATUS_CONFLICT)")
		void refusesInactiveSanction() {
			UUID userId = user();
			SanctionView suspension = suspend(userId, 7);
			sanctions.lift(otherModerator, suspension.id(), "Nhầm");

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> appeals.submit(userId, suspension.id(), "Xin xem lại"));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.SANCTION_STATUS_CONFLICT);
		}

		@Test
		@DisplayName("R9: after appeal.window_days = 14 the appeal is 409 APPEAL_WINDOW_CLOSED")
		void refusesLateAppeal() {
			UUID userId = user();
			SanctionView warning = sanctions
				.issue(new NewSanction(userId, SanctionType.WARNING, null, "Spam", null, moderator));
			jdbc.sql(
					"UPDATE sanctions SET starts_at = now() - INTERVAL '15 days', created_at = now() - INTERVAL '15 days' WHERE id = :id")
				.param("id", warning.id())
				.update();

			BusinessException error = catchThrowableOfType(BusinessException.class,
					() -> appeals.submit(userId, warning.id(), "Muộn"));

			assertThat(error.getCode()).isEqualTo(ErrorCodes.APPEAL_WINDOW_CLOSED);
		}

	}

}

package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.MODERATOR;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.OTHER_MODERATOR;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.REASON_ID;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.REPORTER;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.TARGET_USER;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.openReport;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.reportInReview;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.targetOf;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("Report: FR-MD-01, FR-MD-02, UC-SP-01, UC-AD-02")
class ReportTests {

	private static final ReportDecision DECISION = new ReportDecision(MODERATOR, "Confirmed scam");

	@Nested
	@DisplayName("open (UC-SP-01)")
	class Open {

		@Test
		@DisplayName("a new report is OPEN with the target, its owner, the evidence and the snapshot")
		void opensReport() {
			ReportTarget target = new ReportTarget(ReportTargetType.LISTING, "l-1", TARGET_USER, "{\"title\":\"x\"}");
			EvidenceKeys evidence = new EvidenceKeys(List.of("evidence-images/a.webp"));

			Report report = Report.open(new ReportDraft(REPORTER, REASON_ID, "  fake item  ", evidence), target, NOW);

			assertThat(report.getStatus()).isEqualTo(ReportStatus.OPEN);
			assertThat(report.getReporterId()).isEqualTo(REPORTER);
			assertThat(report.getTargetUserId()).isEqualTo(TARGET_USER);
			assertThat(report.getTargetId()).isEqualTo("l-1");
			assertThat(report.getTargetType()).isEqualTo(ReportTargetType.LISTING);
			assertThat(report.getReasonId()).isEqualTo(REASON_ID);
			assertThat(report.getDescription()).isEqualTo("fake item");
			assertThat(report.evidence()).isEqualTo(evidence);
			assertThat(report.getTargetSnapshot()).isEqualTo("{\"title\":\"x\"}");
			assertThat(report.getCreatedAt()).isEqualTo(NOW);
			assertThat(report.isPenaltyApplied()).isFalse();
		}

		@Test
		@DisplayName("reporting one's own content is 422 SELF_REPORT_NOT_ALLOWED (UC-SP-01 E3)")
		void selfReportIsRefused() {
			ReportTarget own = new ReportTarget(ReportTargetType.USER, REPORTER.toString(), REPORTER, "{}");

			assertThatThrownBy(
					() -> Report.open(new ReportDraft(REPORTER, REASON_ID, null, EvidenceKeys.none()), own, NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "SELF_REPORT_NOT_ALLOWED");
		}

		@Test
		@DisplayName("description: blank becomes none, 500 characters accepted, 501 refused")
		void descriptionLength() {
			ReportTarget target = targetOf(ReportTargetType.USER);

			assertThat(Report.open(draft("  "), target, NOW).getDescription()).isNull();
			assertThat(Report.open(draft("x".repeat(500)), target, NOW).getDescription()).hasSize(500);
			assertThatThrownBy(() -> Report.open(draft("x".repeat(501)), target, NOW))
				.isInstanceOf(InvalidRequestException.class);
		}

		@Test
		@DisplayName("a target id is 1 to 40 characters")
		void targetIdLength() {
			assertThatThrownBy(() -> new ReportTarget(ReportTargetType.MESSAGE, "", TARGET_USER, "{}"))
				.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> new ReportTarget(ReportTargetType.MESSAGE, "1".repeat(41), TARGET_USER, "{}"))
				.isInstanceOf(IllegalArgumentException.class);
		}

		private ReportDraft draft(String description) {
			return new ReportDraft(REPORTER, REASON_ID, description, EvidenceKeys.none());
		}

	}

	@Nested
	@DisplayName("queue (UC-AD-02)")
	class Queue {

		@Test
		@DisplayName("claim: OPEN -> IN_REVIEW with the moderator as assignee (steps 2-3)")
		void claim() {
			Report report = openReport(ReportTargetType.LISTING);

			report.claim(MODERATOR, NOW);

			assertThat(report.getStatus()).isEqualTo(ReportStatus.IN_REVIEW);
			assertThat(report.getAssignedTo()).isEqualTo(MODERATOR);
		}

		@Test
		@DisplayName("a second claim is 409 REPORT_STATUS_CONFLICT")
		void claimTwice() {
			Report report = reportInReview(ReportTargetType.LISTING);

			assertThatThrownBy(() -> report.claim(OTHER_MODERATOR, NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "REPORT_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("reassign hands an IN_REVIEW report to another moderator (A3); an OPEN one cannot be "
				+ "reassigned")
		void reassign() {
			Report report = reportInReview(ReportTargetType.LISTING);

			report.reassign(OTHER_MODERATOR, NOW);

			assertThat(report.getAssignedTo()).isEqualTo(OTHER_MODERATOR);
			assertThat(report.getStatus()).isEqualTo(ReportStatus.IN_REVIEW);
			assertThatThrownBy(() -> openReport(ReportTargetType.LISTING).reassign(MODERATOR, NOW))
				.isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "REPORT_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("uphold: IN_REVIEW -> UPHELD with action, reason, moderator and time (step 7)")
		void uphold() {
			Report report = reportInReview(ReportTargetType.LISTING);

			report.uphold(DECISION, ChosenAction.of(ReportAction.REMOVE_LISTING, null), NOW.plusSeconds(60));

			assertThat(report.getStatus()).isEqualTo(ReportStatus.UPHELD);
			assertThat(report.getActionTaken()).isEqualTo(ReportAction.REMOVE_LISTING);
			assertThat(report.getResolutionNote()).isEqualTo("Confirmed scam");
			assertThat(report.getHandledBy()).isEqualTo(MODERATOR);
			assertThat(report.getHandledAt()).isEqualTo(NOW.plusSeconds(60));
		}

		@Test
		@DisplayName("dismiss: IN_REVIEW -> DISMISSED with action NONE")
		void dismiss() {
			Report report = reportInReview(ReportTargetType.USER);

			report.dismiss(DECISION, NOW);

			assertThat(report.getStatus()).isEqualTo(ReportStatus.DISMISSED);
			assertThat(report.getActionTaken()).isEqualTo(ReportAction.NONE);
			assertThat(report.getHandledBy()).isEqualTo(MODERATOR);
		}

		@Test
		@DisplayName("deciding an OPEN report is refused: claim first (plan R4)")
		void decideFromOpenIsRefused() {
			Report report = openReport(ReportTargetType.USER);

			assertThatThrownBy(() -> report.dismiss(DECISION, NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "REPORT_STATUS_CONFLICT");
			assertThatThrownBy(() -> report.uphold(DECISION, ChosenAction.none(), NOW))
				.isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "REPORT_STATUS_CONFLICT");
		}

		@Test
		@DisplayName("a decision without a reason is 422 REASON_REQUIRED (E2) and changes nothing")
		void reasonRequired() {
			Report report = reportInReview(ReportTargetType.USER);
			ReportDecision noReason = new ReportDecision(MODERATOR, " ");

			assertThatThrownBy(() -> report.uphold(noReason, ChosenAction.of(ReportAction.WARN, null), NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
			assertThatThrownBy(() -> report.dismiss(noReason, NOW)).isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
			assertThat(report.getStatus()).isEqualTo(ReportStatus.IN_REVIEW);
		}

		@Test
		@DisplayName("an action that does not fit the target is 422 INVALID_REPORT_ACTION (plan R5)")
		void actionMustFitTarget() {
			Report report = reportInReview(ReportTargetType.USER);

			assertThatThrownBy(() -> report.uphold(DECISION, ChosenAction.of(ReportAction.REMOVE_LISTING, null), NOW))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "INVALID_REPORT_ACTION");
			assertThat(report.getStatus()).isEqualTo(ReportStatus.IN_REVIEW);
		}

		static Stream<Arguments> commands() {
			Consumer<Report> claim = report -> report.claim(OTHER_MODERATOR, NOW);
			Consumer<Report> reassign = report -> report.reassign(OTHER_MODERATOR, NOW);
			Consumer<Report> uphold = report -> report.uphold(DECISION, ChosenAction.none(), NOW);
			Consumer<Report> dismiss = report -> report.dismiss(DECISION, NOW);
			return Stream.of(Arguments.of("claim", claim), Arguments.of("reassign", reassign),
					Arguments.of("uphold", uphold), Arguments.of("dismiss", dismiss));
		}

		@ParameterizedTest(name = "{0} on an UPHELD or DISMISSED report")
		@MethodSource("commands")
		@DisplayName("UPHELD and DISMISSED refuse every command with 409 VERSION_CONFLICT (state summary)")
		void decidedReportIsFinal(String name, Consumer<Report> command) {
			Report upheld = reportInReview(ReportTargetType.USER);
			upheld.uphold(DECISION, ChosenAction.of(ReportAction.WARN, null), NOW);
			Report dismissed = reportInReview(ReportTargetType.USER);
			dismissed.dismiss(DECISION, NOW);

			for (Report decided : List.of(upheld, dismissed)) {
				assertThatThrownBy(() -> command.accept(decided)).isInstanceOf(ConflictException.class)
					.hasFieldOrPropertyWithValue("code", "VERSION_CONFLICT");
			}
		}

		@Test
		@DisplayName("a stale version is 409 VERSION_CONFLICT (E1)")
		void staleVersion() {
			Report report = openReport(ReportTargetType.USER);

			report.requireVersion(0);
			assertThatThrownBy(() -> report.requireVersion(1)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "VERSION_CONFLICT");
		}

	}

	@Nested
	@DisplayName("auto-dismiss and penalty")
	class SystemMoves {

		@Test
		@DisplayName("an OPEN report whose target was deleted is DISMISSED by the system, once (A2, plan R6)")
		void dismissBecauseTargetDeleted() {
			Report report = openReport(ReportTargetType.LISTING);

			assertThat(report.dismissBecauseTargetDeleted(NOW)).isTrue();
			assertThat(report.dismissBecauseTargetDeleted(NOW)).isFalse();
			assertThat(report.getStatus()).isEqualTo(ReportStatus.DISMISSED);
			assertThat(report.getHandledBy()).isNull();
			assertThat(report.getResolutionNote()).isEqualTo(Report.TARGET_DELETED_NOTE);
			assertThat(report.getActionTaken()).isEqualTo(ReportAction.NONE);
		}

		@Test
		@DisplayName("an IN_REVIEW report stays with its moderator when the target is deleted")
		void inReviewIsNotAutoDismissed() {
			Report report = reportInReview(ReportTargetType.LISTING);

			assertThat(report.dismissBecauseTargetDeleted(NOW)).isFalse();
			assertThat(report.getStatus()).isEqualTo(ReportStatus.IN_REVIEW);
		}

		@Test
		@DisplayName("the -5 penalty is marked applied once per upheld report (FR-MD-03)")
		void penaltyOnce() {
			Report report = reportInReview(ReportTargetType.USER);
			report.uphold(DECISION, ChosenAction.of(ReportAction.WARN, null), NOW);

			assertThat(report.markPenaltyApplied(NOW)).isTrue();
			assertThat(report.markPenaltyApplied(NOW)).isFalse();
			assertThat(report.isPenaltyApplied()).isTrue();
		}

		@Test
		@DisplayName("a report that is not UPHELD carries no penalty")
		void penaltyOnlyWhenUpheld() {
			Report report = reportInReview(ReportTargetType.USER);

			assertThatThrownBy(() -> report.markPenaltyApplied(NOW)).isInstanceOf(ConflictException.class)
				.hasFieldOrPropertyWithValue("code", "REPORT_STATUS_CONFLICT");
		}

	}

}

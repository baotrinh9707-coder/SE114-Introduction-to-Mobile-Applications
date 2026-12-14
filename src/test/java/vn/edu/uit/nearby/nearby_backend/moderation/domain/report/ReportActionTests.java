package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import vn.edu.uit.nearby.nearby_backend.moderation.domain.sanction.SanctionType;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("ReportAction and ChosenAction: FR-MD-02 actions per target (plan R5)")
class ReportActionTests {

	@ParameterizedTest(name = "{0} on {1}: {2}")
	@CsvSource({ "NONE, LISTING, true", "NONE, USER, true", "NONE, MESSAGE, true", "NONE, REVIEW, true",
			"REMOVE_LISTING, LISTING, true", "REMOVE_LISTING, USER, false", "REMOVE_LISTING, MESSAGE, false",
			"REMOVE_LISTING, REVIEW, false", "HIDE_REVIEW, LISTING, false", "HIDE_REVIEW, USER, false",
			"HIDE_REVIEW, MESSAGE, false", "HIDE_REVIEW, REVIEW, true", "WARN, LISTING, true", "WARN, USER, true",
			"WARN, MESSAGE, true", "WARN, REVIEW, true", "SUSPEND, LISTING, true", "SUSPEND, USER, true",
			"SUSPEND, MESSAGE, true", "SUSPEND, REVIEW, true", "BAN, LISTING, true", "BAN, USER, true",
			"BAN, MESSAGE, true", "BAN, REVIEW, true" })
	@DisplayName("compatibility matrix target x action")
	void compatibilityMatrix(ReportAction action, ReportTargetType target, boolean applicable) {
		assertThat(action.isApplicableTo(target)).isEqualTo(applicable);
		Integer days = action == ReportAction.SUSPEND ? 7 : null;
		ChosenAction chosen = ChosenAction.of(action, days);
		if (applicable) {
			assertThatCode(() -> chosen.requireApplicableTo(target)).doesNotThrowAnyException();
		}
		else {
			assertThatThrownBy(() -> chosen.requireApplicableTo(target))
				.isInstanceOf(UnprocessableRequestException.class)
				.hasFieldOrPropertyWithValue("code", "INVALID_REPORT_ACTION");
		}
	}

	@Test
	@DisplayName("account actions issue WARNING, SUSPENSION, PERMANENT_BAN; content actions issue none")
	void sanctionTypes() {
		assertThat(ReportAction.WARN.sanctionType()).contains(SanctionType.WARNING);
		assertThat(ReportAction.SUSPEND.sanctionType()).contains(SanctionType.SUSPENSION);
		assertThat(ReportAction.BAN.sanctionType()).contains(SanctionType.PERMANENT_BAN);
		assertThat(ReportAction.REMOVE_LISTING.isAccountAction()).isFalse();
		assertThat(ReportAction.HIDE_REVIEW.isAccountAction()).isFalse();
		assertThat(ReportAction.NONE.isAccountAction()).isFalse();
		assertThat(ReportAction.BAN.isAccountAction()).isTrue();
	}

	@ParameterizedTest(name = "SUSPEND {0} days accepted")
	@ValueSource(ints = { 1, 7, 30 })
	void suspendAcceptsTheThreeDurations(int days) {
		assertThat(ChosenAction.of(ReportAction.SUSPEND, days).suspension())
			.hasValueSatisfying(suspension -> assertThat(suspension.days()).isEqualTo(days));
	}

	@ParameterizedTest(name = "SUSPEND {0} days refused")
	@ValueSource(ints = { 0, 2, 6, 8, 29, 31 })
	void suspendRefusesOtherDurations(int days) {
		assertThatThrownBy(() -> ChosenAction.of(ReportAction.SUSPEND, days))
			.isInstanceOf(InvalidRequestException.class)
			.hasFieldOrPropertyWithValue("code", "VALIDATION_FAILED");
	}

	@Test
	@DisplayName("SUSPEND without a duration and WARN with one are refused (400 durationDays)")
	void durationOnlyForSuspend() {
		assertThatThrownBy(() -> ChosenAction.of(ReportAction.SUSPEND, null))
			.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> ChosenAction.of(ReportAction.WARN, 7)).isInstanceOf(InvalidRequestException.class);
		assertThat(ChosenAction.none().action()).isEqualTo(ReportAction.NONE);
		assertThat(ChosenAction.none().suspension()).isEmpty();
	}

}

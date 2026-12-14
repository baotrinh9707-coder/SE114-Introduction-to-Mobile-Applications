package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.ModerationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.APPLY_PENALTY;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.HIDE_REVIEW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.REFUND;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.RELEASE;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeAction.RESTORE_SCORE;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.IN_REVIEW;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.OPEN;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.RESOLVED_REJECTED;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.RESOLVED_UPHELD;
import static vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute.DisputeStatus.WITHDRAWN;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

@DisplayName("Dispute rules: dispute rows of tab:sm-moderation, FR-MD-07 window and actions (plan D6, R19)")
class DisputeRulesTests {

	private static final Duration SEVEN_DAYS = Duration.ofDays(7);

	static Stream<Arguments> allowedEdges() {
		return Stream.of(Arguments.of(OPEN, IN_REVIEW), Arguments.of(OPEN, WITHDRAWN),
				Arguments.of(IN_REVIEW, RESOLVED_UPHELD), Arguments.of(IN_REVIEW, RESOLVED_REJECTED));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("allowedEdges")
	void everyEdgeOfTheTableIsAllowed(DisputeStatus from, DisputeStatus to) {
		assertThat(from.canMoveTo(to)).isTrue();
	}

	@Test
	@DisplayName("no other edge exists; RESOLVED_* and WITHDRAWN are final; OPEN and IN_REVIEW are open")
	void everyOtherEdgeIsRefused() {
		Set<String> allowed = new HashSet<>();
		allowedEdges().forEach(edge -> allowed.add(edge.get()[0] + ">" + edge.get()[1]));
		for (DisputeStatus from : DisputeStatus.values()) {
			for (DisputeStatus to : DisputeStatus.values()) {
				assertThat(from.canMoveTo(to)).as(from + " -> " + to).isEqualTo(allowed.contains(from + ">" + to));
			}
			assertThat(from.isOpen()).isEqualTo(from == OPEN || from == IN_REVIEW);
		}
	}

	@Test
	@DisplayName("window after completion: 7 d - 1 s and 7 d open, 7 d + 1 s 409 DISPUTE_WINDOW_CLOSED")
	void sevenDayWindow() {
		Instant completedAt = NOW;
		DisputeWindow window = DisputeWindow.after(completedAt, SEVEN_DAYS);

		assertThat(window.isOpenAt(completedAt.plus(SEVEN_DAYS).minusSeconds(1))).isTrue();
		assertThat(window.isOpenAt(completedAt.plus(SEVEN_DAYS))).isTrue();
		assertThatThrownBy(() -> window.requireOpenAt(completedAt.plus(SEVEN_DAYS).plusSeconds(1)))
			.isInstanceOf(ConflictException.class)
			.hasFieldOrPropertyWithValue("code", "DISPUTE_WINDOW_CLOSED");
	}

	@Test
	@DisplayName("an ACCEPTED transaction is always in the window; NO_SHOW closes at the contest deadline")
	void otherAnchors() {
		assertThat(DisputeWindow.whileTransactionOpen().isOpenAt(NOW.plus(Duration.ofDays(365)))).isTrue();
		assertThatCode(() -> DisputeWindow.whileTransactionOpen().requireOpenAt(NOW)).doesNotThrowAnyException();
		DisputeWindow noShow = DisputeWindow.until(NOW.plus(Duration.ofHours(48)));
		assertThat(noShow.isOpenAt(NOW.plus(Duration.ofHours(48)))).isTrue();
		assertThat(noShow.isOpenAt(NOW.plus(Duration.ofHours(48)).plusSeconds(1))).isFalse();
	}

	@Test
	@DisplayName("REFUND and RELEASE together are 422 INVALID_DISPUTE_ACTION")
	void refundAndReleaseExcludeEachOther() {
		assertThatThrownBy(() -> DisputeActions.forType(DisputeType.PAYMENT, Set.of(REFUND, RELEASE)))
			.isInstanceOf(UnprocessableRequestException.class)
			.hasFieldOrPropertyWithValue("code", "INVALID_DISPUTE_ACTION");
	}

	@Test
	@DisplayName("a REVIEW dispute moves no money; HIDE_REVIEW fits only a REVIEW dispute")
	void actionsFitTheType() {
		assertThatThrownBy(() -> DisputeActions.forType(DisputeType.REVIEW, Set.of(REFUND)))
			.isInstanceOf(UnprocessableRequestException.class);
		assertThatThrownBy(() -> DisputeActions.forType(DisputeType.TRANSACTION, Set.of(HIDE_REVIEW)))
			.isInstanceOf(UnprocessableRequestException.class);
		assertThat(DisputeActions.forType(DisputeType.REVIEW, Set.of(HIDE_REVIEW, RESTORE_SCORE)).movesMoney())
			.isFalse();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = DisputeType.class, names = { "TRANSACTION", "PAYMENT", "NO_SHOW" })
	@DisplayName("money actions fit TRANSACTION, PAYMENT and NO_SHOW disputes")
	void moneyActionsFit(DisputeType type) {
		DisputeActions actions = DisputeActions.forType(type, Set.of(REFUND, APPLY_PENALTY));

		assertThat(actions.movesMoney()).isTrue();
		assertThat(actions.contains(REFUND)).isTrue();
		assertThat(actions.toColumn()).containsExactly("REFUND", "APPLY_PENALTY");
	}

	@Test
	@DisplayName("actions round-trip through the varchar[] column; no column means no actions")
	void columnRoundTrip() {
		DisputeActions actions = DisputeActions.forType(DisputeType.REVIEW, Set.of(RESTORE_SCORE, HIDE_REVIEW));

		assertThat(DisputeActions.fromColumn(actions.toColumn())).isEqualTo(actions);
		assertThat(DisputeActions.fromColumn(null).actions()).isEmpty();
		assertThat(DisputeOutcome.UPHELD.status()).isEqualTo(RESOLVED_UPHELD);
		assertThat(DisputeOutcome.REJECTED.status()).isEqualTo(RESOLVED_REJECTED);
	}

}

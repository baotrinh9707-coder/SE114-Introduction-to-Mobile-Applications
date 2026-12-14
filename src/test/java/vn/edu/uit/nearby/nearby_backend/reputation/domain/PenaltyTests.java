package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.NOW;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;

class PenaltyTests {

	private static PenaltySource source(PenaltyKind kind) {
		return new PenaltySource(UUID.randomUUID(), kind, UUID.randomUUID(), UUID.randomUUID(), NOW);
	}

	@Test
	@DisplayName("FR-TX-11: a confirmed no-show counts at once")
	void confirmedCountsAtOnce() {
		Penalty penalty = Penalty.confirmed(source(PenaltyKind.NO_SHOW), NOW);

		assertThat(penalty.getStatus()).isEqualTo(PenaltyStatus.APPLIED);
		assertThat(penalty.counts()).isTrue();
		assertThat(penalty.activateIfDue(NOW)).isFalse();
	}

	@Test
	@DisplayName("FR-TX-10, BR-13, D3: a late cancellation counts only after the 7-day dispute window")
	void lateCancelAfterTheWindow() {
		Penalty penalty = Penalty.afterDisputeWindow(source(PenaltyKind.LATE_CANCEL), Duration.ofDays(7), NOW);

		assertThat(penalty.getStatus()).isEqualTo(PenaltyStatus.PENDING);
		assertThat(penalty.activateIfDue(NOW.plus(Duration.ofDays(7)).minusSeconds(1))).isFalse();
		assertThat(penalty.activateIfDue(NOW.plus(Duration.ofDays(7)))).isTrue();
		assertThat(penalty.activateIfDue(NOW.plus(Duration.ofDays(8)))).isFalse();
		assertThat(penalty.counts()).isTrue();
	}

	@Test
	@DisplayName("FR-RP-11: a reversed penalty never counts; reversing twice changes nothing")
	void reverseIsIdempotent() {
		Penalty penalty = Penalty.confirmed(source(PenaltyKind.REPORT), NOW);

		assertThat(penalty.reverse("DISPUTE_UPHELD " + "x".repeat(300), NOW)).isTrue();
		assertThat(penalty.reverse("again", NOW)).isFalse();

		assertThat(penalty.counts()).isFalse();
		assertThat(penalty.getReason()).hasSize(Penalty.MAX_REASON_CHARS);
		assertThat(penalty.activateIfDue(NOW.plus(Duration.ofDays(30)))).isFalse();
	}

	@Test
	@DisplayName("ReputationHold: released once; snapshot and stats copy the result")
	void holdAndCopies() {
		ReputationHold hold = new ReputationHold(UUID.randomUUID(), UUID.randomUUID(), NOW);
		assertThat(hold.isActive()).isTrue();
		assertThat(hold.release(NOW)).isTrue();
		assertThat(hold.release(NOW)).isFalse();
		assertThat(hold.isActive()).isFalse();

		ReputationResult result = ReputationCalculator.compute(ReputationFixtures.fiveStarsToday(3),
				new PenaltyCounts(1, 1, 0), 3, NOW, ReputationFixtures.SRS_RULES);
		UUID user = UUID.randomUUID();
		ReputationSnapshot snapshot = new ReputationSnapshot(user, result, TriggerType.EVENT, null, NOW);
		assertThat(snapshot.toResult()).isEqualTo(result);

		UserTradeStats stats = UserTradeStats.baseline(user, BigDecimal.valueOf(50), NOW);
		assertThat(stats.getCurrentTier()).isEqualTo(ReputationTier.NEW);
		stats.copy(result, new CompletedTrades(1, 2), NOW);
		stats.markNightlyRun(NOW);
		assertThat(stats.getCurrentScore()).isEqualByComparingTo("68.00");
		assertThat(stats.getCompletedCount()).isEqualTo(3);
		assertThat(stats.getNoshowCount()).isEqualTo(1);
		assertThat(stats.getComputedAt()).isEqualTo(NOW);
	}

}

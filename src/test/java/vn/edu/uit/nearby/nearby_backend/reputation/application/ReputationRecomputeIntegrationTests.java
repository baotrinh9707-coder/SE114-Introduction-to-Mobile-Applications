package vn.edu.uit.nearby.nearby_backend.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import vn.edu.uit.nearby.nearby_backend.identity.UserRegistered;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.LateCancellationRecorded;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;

/**
 * UC-SY-01 and UC-SY-04 against PostGIS: listeners delivered twice, the publication job,
 * the penalty job and the nightly run (FR-RP-01, FR-RP-04, FR-RP-09, FR-TX-10/11; TX-W4,
 * TX-W5, LS-W7).
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
class ReputationRecomputeIntegrationTests extends ReputationTestSupport {

	@Autowired
	ReviewService reviews;

	@Autowired
	ReviewPublicationJob publicationJob;

	@Autowired
	PenaltyActivationJob penaltyJob;

	@Autowired
	NightlyRecomputeJob nightlyJob;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Test
	@DisplayName("FR-RP-01: UserRegistered delivered twice gives one 50 / NEW snapshot")
	void initialScore() {
		UUID user = UUID.randomUUID();

		publish(new UserRegistered(user, Instant.now()));
		awaitSnapshots(user, 1);
		publish(new UserRegistered(user, Instant.now()));
		publish(new TransactionCompleted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), user, 0, false,
				Instant.now()));
		awaitSnapshots(user, 2);

		assertThat(jdbc
			.sql("SELECT count(*) FROM reputation_snapshots WHERE user_id = :u AND score = 50 "
					+ "AND tier = 'NEW' AND trigger_type = 'EVENT'")
			.param("u", user)
			.query(Long.class)
			.single()).isEqualTo(2);
		assertThat(snapshotCount(user)).isEqualTo(2);
		assertThat(currentTier(user)).isEqualTo("NEW");
	}

	@Test
	@DisplayName("TX-W5, D7: TransactionCompleted recomputes both parties with their completed count")
	void completedTransactionCountsForBoth() {
		completedTransaction(buyer, seller);

		awaitSnapshots(buyer, 1);
		awaitSnapshots(seller, 1);
		assertThat(jdbc.sql("SELECT completed_as_buyer FROM user_trade_stats WHERE user_id = :u")
			.param("u", buyer)
			.query(Integer.class)
			.single()).isOne();
		assertThat(jdbc.sql("SELECT completed_trade_count FROM reputation_snapshots WHERE user_id = :u")
			.param("u", seller)
			.query(Integer.class)
			.list()).containsOnly(1);
	}

	@Test
	@DisplayName("FR-RP-04, UC-SY-04: a single review is published after 3 days by the 15-minute job, not before; "
			+ "twice changes nothing; the reviewee is recomputed (62.5)")
	void publicationJob() {
		UUID transactionId = completedTransaction(buyer, seller);
		awaitSnapshots(seller, 1);
		reviews.submit(buyer, transactionId, new ReviewDraft(5, List.of(), true, null));
		Instant publishAt = Instant.now().plus(Duration.ofDays(3));

		assertThat(publicationJob.runAt(publishAt.minus(Duration.ofMinutes(5)))).isZero();
		assertThat(reviewStatuses(transactionId)).containsExactly("PENDING");
		assertThat(publicationJob.runAt(publishAt.plus(Duration.ofMinutes(15)))).isOne();
		assertThat(publicationJob.runAt(publishAt.plus(Duration.ofMinutes(30)))).isZero();

		assertThat(reviewStatuses(transactionId)).containsExactly("PUBLISHED");
		awaitSnapshots(seller, 2);
		await().atMost(ASYNC).until(() -> currentScore(seller).doubleValue() > 62);
	}

	@Test
	@DisplayName("UC-SY-04: the scheduled run() publishes due reviews with the real clock")
	void scheduledRun() {
		UUID transactionId = completedTransaction(buyer, seller);
		reviews.submit(buyer, transactionId, new ReviewDraft(4, List.of(), true, null));
		jdbc.sql("UPDATE reviews SET publish_at = now() - interval '1 minute' WHERE transaction_id = :t")
			.param("t", transactionId)
			.update();

		publicationJob.run();

		assertThat(reviewStatuses(transactionId)).containsExactly("PUBLISHED");
	}

	@Test
	@DisplayName("FR-TX-11, TX-W4: NoShowConfirmed delivered twice is one penalty: 50 - 2 = 48")
	void noShow() {
		UUID user = UUID.randomUUID();
		NoShowConfirmed event = new NoShowConfirmed(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), user,
				Instant.now());

		publish(event);
		awaitScore(user, "48.00");
		publish(event);
		publish(new UserRegistered(user, Instant.now()));
		awaitSnapshots(user, 2);

		assertThat(penaltyRows(user)).isOne();
		assertThat(snapshotCount(user)).isEqualTo(2);
		assertThat(currentScore(user)).isEqualByComparingTo("48.00");
	}

	@Test
	@DisplayName("FR-TX-10, BR-13, D3: a late cancellation counts only after the 7-day dispute window; "
			+ "the job applies it once")
	void lateCancellation() {
		UUID user = UUID.randomUUID();
		Instant cancelledAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
		LateCancellationRecorded event = new LateCancellationRecorded(UUID.randomUUID(), user, UUID.randomUUID(),
				cancelledAt);
		publish(event);
		publish(event);
		awaitSnapshots(user, 1);
		await().atMost(ASYNC).until(() -> penaltyRows(user) == 1);

		assertThat(penaltyJob.runAt(cancelledAt.plus(Duration.ofDays(7)).minusSeconds(1))).isZero();
		assertThat(currentScore(user)).isEqualByComparingTo("50.00");
		assertThat(penaltyJob.runAt(cancelledAt.plus(Duration.ofDays(7)))).isOne();
		assertThat(penaltyJob.runAt(cancelledAt.plus(Duration.ofDays(8)))).isZero();
		penaltyJob.run();

		assertThat(currentScore(user)).isEqualByComparingTo("48.00");
		assertThat(jdbc.sql("SELECT late_cancel_count FROM user_trade_stats WHERE user_id = :u")
			.param("u", user)
			.query(Integer.class)
			.single()).isOne();
	}

	@Test
	@DisplayName("FR-RP-09, D8: the nightly run at the same instant writes nothing for an unchanged user; "
			+ "a decayed score is written once")
	void nightly() {
		UUID transactionId = completedTransaction(buyer, seller);
		reviews.submit(buyer, transactionId, new ReviewDraft(5, List.of(), true, null));
		reviews.submit(seller, transactionId, new ReviewDraft(5, List.of(), true, null));
		awaitSnapshots(seller, 2);
		awaitSnapshots(buyer, 2);
		Instant later = Instant.now().plus(Duration.ofDays(45));

		nightlyJob.run();
		long unchanged = snapshotCount(seller);
		nightlyJob.runAt(later);
		long afterFirstRun = snapshotCount(seller);
		nightlyJob.runAt(later);

		assertThat(unchanged).isEqualTo(2);
		assertThat(afterFirstRun).isEqualTo(3);
		assertThat(snapshotCount(seller)).isEqualTo(3);
		assertThat(jdbc
			.sql("SELECT trigger_type FROM reputation_snapshots WHERE user_id = :u "
					+ "ORDER BY computed_at DESC LIMIT 1")
			.param("u", seller)
			.query(String.class)
			.single()).isEqualTo("NIGHTLY");
	}

	@Test
	@DisplayName("LS-W7: a changed score is copied onto the seller's listings (SellerScores)")
	void sellerScoreCopy() {
		UUID transactionId = completedTransaction(buyer, seller);
		UUID listing = activeListing(seller);
		reviews.submit(buyer, transactionId, new ReviewDraft(5, List.of(), true, null));
		reviews.submit(seller, transactionId, new ReviewDraft(5, List.of(), true, null));

		await().atMost(ASYNC)
			.until(() -> jdbc.sql("SELECT seller_score FROM listings WHERE id = :id")
				.param("id", listing)
				.query(BigDecimal.class)
				.optional()
				.filter(score -> score.doubleValue() > 62)
				.isPresent());
		assertThat(jdbc.sql("SELECT seller_tier FROM listings WHERE id = :id")
			.param("id", listing)
			.query(String.class)
			.single()).isEqualTo("NEW");
	}

	@Test
	@DisplayName("NT-W3, D9: completion invites both parties once; a published review notifies the reviewee")
	void reviewNotifications() {
		UUID transactionId = completedTransaction(buyer, seller);
		await().atMost(ASYNC)
			.until(() -> notifications(buyer, "REVIEW_INVITE") == 1 && notifications(seller, "REVIEW_INVITE") == 1);

		reviews.submit(buyer, transactionId, new ReviewDraft(5, List.of(), true, null));
		reviews.submit(seller, transactionId, new ReviewDraft(4, List.of(), true, null));

		await().atMost(ASYNC)
			.until(() -> notifications(seller, "REVIEW_PUBLISHED") == 1
					&& notifications(buyer, "REVIEW_PUBLISHED") == 1);
		assertThat(jdbc.sql("SELECT deep_link FROM notifications WHERE recipient_id = :u AND type = 'REVIEW_INVITE'")
			.param("u", buyer)
			.query(String.class)
			.single()).isEqualTo("app://transactions/" + transactionId);
		assertThat(notifications(buyer, "REVIEW_INVITE")).isOne();
	}

	private long notifications(UUID user, String type) {
		return jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = :u AND type = :t")
			.param("u", user)
			.param("t", type)
			.query(Long.class)
			.single();
	}

	private long penaltyRows(UUID user) {
		return jdbc.sql("SELECT count(*) FROM reputation_penalties WHERE user_id = :u")
			.param("u", user)
			.query(Long.class)
			.single();
	}

}

package vn.edu.uit.nearby.nearby_backend.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import vn.edu.uit.nearby.nearby_backend.identity.ProfileReputation;
import vn.edu.uit.nearby.nearby_backend.identity.ReputationSummary;
import vn.edu.uit.nearby.nearby_backend.reputation.ModeratedReview;
import vn.edu.uit.nearby.nearby_backend.reputation.ModerationPenalties;
import vn.edu.uit.nearby.nearby_backend.reputation.PenaltyKind;
import vn.edu.uit.nearby.nearby_backend.reputation.ReputationLookup;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewModeration;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.LateCancellationRecorded;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;

/**
 * The facades Moderation calls (RP-W1..W4, MD-W1) and the identity SPI (ID-W2), through
 * their public types; each one idempotent.
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
class ReputationModuleApiIntegrationTests extends ReputationTestSupport {

	@Autowired
	ReviewService reviews;

	@Autowired
	ReviewModeration moderation;

	@Autowired
	ModerationPenalties penalties;

	@Autowired
	ReputationLookup lookup;

	@Autowired
	List<ProfileReputation> profileReputations;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private final UUID moderator = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	private Review publishedReviewOfSeller(UUID transactionId, int stars) {
		Review review = reviews.submit(buyer, transactionId, new ReviewDraft(stars, List.of(), true, null));
		reviews.submit(seller, transactionId, new ReviewDraft(5, List.of(), true, null));
		return review;
	}

	@Test
	@DisplayName("FR-RP-11, RP-W1: after hiding a review, R equals R computed without it; hiding twice changes nothing")
	void hideReview() {
		Review kept = publishedReviewOfSeller(completedTransaction(buyer, seller), 5);
		Review hidden = reviews.submit(buyer, completedTransaction(buyer, seller),
				new ReviewDraft(1, List.of("RUDE"), false, "Tệ"));
		reviews.submit(seller, hidden.getTransactionId(), new ReviewDraft(5, List.of(), true, null));
		await().atMost(ASYNC).until(() -> lookup.current(seller).publishedReviewCount() == 2);
		awaitSnapshots(seller, 4);

		moderation.hide(hidden.getId(), moderator, "REVIEW dispute upheld");
		moderation.hide(hidden.getId(), moderator, "again");

		awaitScore(seller, "62.50");
		assertThat(moderation.find(hidden.getId())).hasValueSatisfying(review -> {
			assertThat(review.status()).isEqualTo("HIDDEN");
			assertThat(review.tagCodes()).containsExactly("RUDE");
		});
		assertThat(moderation.find(kept.getId()).map(ModeratedReview::status)).contains("PUBLISHED");
		assertThat(moderation.find(UUID.randomUUID())).isEmpty();
		assertThatThrownBy(() -> moderation.hide(UUID.randomUUID(), moderator, "x"))
			.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo("REVIEW_NOT_FOUND"));
	}

	@Test
	@DisplayName("FR-MD-03, RP-W2: -5 exactly once per upheld report; its reversal restores the score")
	void reportPenalty() {
		UUID user = UUID.randomUUID();
		UUID report = UUID.randomUUID();

		transaction.executeWithoutResult(status -> {
			penalties.applyReportPenalty(report, user);
			penalties.applyReportPenalty(report, user);
		});
		assertThat(currentScore(user)).isEqualByComparingTo("45.00");
		assertThat(snapshotCount(user)).isOne();

		transaction.executeWithoutResult(status -> {
			penalties.reverseReportPenalty(report, "DISPUTE_UPHELD");
			penalties.reverseReportPenalty(report, "DISPUTE_UPHELD");
		});
		assertThat(currentScore(user)).isEqualByComparingTo("50.00");
		assertThat(snapshotCount(user)).isEqualTo(2);
	}

	@Test
	@DisplayName("FR-MD-07, RP-W3 reading S14: an open dispute freezes the transaction's penalty; release restores it")
	void freezeAndUnfreeze() {
		UUID transactionId = UUID.randomUUID();
		UUID dispute = UUID.randomUUID();
		UUID user = UUID.randomUUID();
		publish(new NoShowConfirmed(UUID.randomUUID(), transactionId, UUID.randomUUID(), user, Instant.now()));
		awaitScore(user, "48.00");

		transaction.executeWithoutResult(status -> {
			penalties.freeze(dispute, transactionId);
			penalties.freeze(dispute, transactionId);
		});
		assertThat(currentScore(user)).isEqualByComparingTo("50.00");
		transaction.executeWithoutResult(status -> penalties.reverse(UUID.randomUUID(), PenaltyKind.NO_SHOW));
		assertThat(jdbc.sql("SELECT count(*) FROM reputation_holds WHERE transaction_id = :t")
			.param("t", transactionId)
			.query(Long.class)
			.single()).isOne();

		transaction.executeWithoutResult(status -> {
			penalties.unfreeze(dispute, transactionId);
			penalties.unfreeze(dispute, transactionId);
		});
		assertThat(currentScore(user)).isEqualByComparingTo("48.00");
	}

	@Test
	@DisplayName("FR-MD-07: a freeze takes the frozen transaction's reviews and penalties out of the score")
	void freezeExcludesReviews() {
		UUID transactionId = completedTransaction(buyer, seller);
		publishedReviewOfSeller(transactionId, 5);
		awaitScore(seller, "62.50");
		UUID dispute = UUID.randomUUID();

		transaction.executeWithoutResult(status -> penalties.freeze(dispute, transactionId));
		assertThat(currentScore(seller)).isEqualByComparingTo("50.00");

		transaction.executeWithoutResult(status -> penalties.unfreeze(dispute, transactionId));
		assertThat(currentScore(seller).doubleValue()).isGreaterThan(62.4);
	}

	@Test
	@DisplayName("UC-AD-06 A2, RP-W3: reversing a late-cancellation penalty twice removes it once; REPORT is refused")
	void reverseLateCancel() {
		UUID user = UUID.randomUUID();
		UUID transactionId = UUID.randomUUID();
		publish(new LateCancellationRecorded(transactionId, user, UUID.randomUUID(), Instant.now()));
		await().atMost(ASYNC)
			.until(() -> jdbc.sql("SELECT count(*) FROM reputation_penalties WHERE user_id = :u")
				.param("u", user)
				.query(Long.class)
				.single() == 1);

		transaction.executeWithoutResult(status -> {
			penalties.reverse(transactionId, PenaltyKind.LATE_CANCEL);
			penalties.reverse(transactionId, PenaltyKind.LATE_CANCEL);
		});

		assertThat(jdbc.sql("SELECT status FROM reputation_penalties WHERE user_id = :u")
			.param("u", user)
			.query(String.class)
			.single()).isEqualTo("REVERSED");
		assertThatThrownBy(() -> penalties.reverse(transactionId, PenaltyKind.REPORT))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("ID-W2, D10: the profile SPI answers 50 / NEW for an unknown user and the live counts otherwise")
	void profileReputation() {
		assertThat(profileReputations).hasSize(1);
		ReputationSummary unknown = profileReputations.getFirst().reputationOf(UUID.randomUUID());
		assertThat(unknown).isEqualTo(new ReputationSummary(new BigDecimal("50.0"), "NEW", 0, 0, null));

		publishedReviewOfSeller(completedTransaction(buyer, seller), 5);
		awaitScore(seller, "62.50");

		ReputationSummary summary = profileReputations.getFirst().reputationOf(seller);
		assertThat(summary.score()).isEqualByComparingTo("62.5");
		assertThat(summary.tier()).isEqualTo("NEW");
		assertThat(summary.reviewCount()).isOne();
		assertThat(summary.completedCount()).isOne();
		assertThat(lookup.current(seller).score()).isEqualByComparingTo("62.5");
	}

}

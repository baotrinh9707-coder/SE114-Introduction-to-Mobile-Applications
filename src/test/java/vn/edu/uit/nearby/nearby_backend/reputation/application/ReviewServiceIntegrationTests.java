package vn.edu.uit.nearby.nearby_backend.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.Review;
import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewStatus;
import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionUpstreamFacades;

/**
 * UC-RV-01 against PostGIS with real transactions: main flow, A1, A3, E1-E5, FR-RP-04
 * edit and the same-pair factor (FR-RP-06, reading S4).
 */
@IntegrationTest
@Import(TransactionUpstreamFacades.class)
class ReviewServiceIntegrationTests extends ReputationTestSupport {

	@Autowired
	ReviewService reviews;

	@Autowired
	ReviewPublicationJob publicationJob;

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	private static ReviewDraft fiveStars(String... tags) {
		return new ReviewDraft(5, List.of(tags), true, "Người bán dễ thương");
	}

	private static String codeOf(Throwable ex) {
		return ((BusinessException) ex).getCode();
	}

	@Test
	@DisplayName("UC-RV-01 main flow: PENDING, publish_at = created + 3 days, c = 1, tags stored")
	void submitIsPending() {
		UUID transactionId = completedTransaction(buyer, seller);

		Review review = reviews.submit(buyer, transactionId, fiveStars("FRIENDLY", "AS_DESCRIBED"));

		assertThat(review.getStatus()).isEqualTo(ReviewStatus.PENDING);
		assertThat(review.getPublishAt()).isEqualTo(review.getCreatedAt().plus(Duration.ofDays(3)));
		assertThat(review.getCFactor()).isEqualByComparingTo("1.000");
		assertThat(review.getRevieweeId()).isEqualTo(seller);
		assertThat(jdbc.sql("SELECT count(*) FROM review_tag_selections WHERE review_id = :r")
			.param("r", review.getId())
			.query(Long.class)
			.single()).isEqualTo(2);
	}

	@Test
	@DisplayName("UC-RV-01 A1, FR-RP-04: the partner's review publishes both at once")
	void partnerReviewPublishesBoth() {
		UUID transactionId = completedTransaction(buyer, seller);
		reviews.submit(buyer, transactionId, fiveStars());

		reviews.submit(seller, transactionId, new ReviewDraft(4, List.of("PUNCTUAL"), true, null));

		assertThat(reviewStatuses(transactionId)).containsExactly("PUBLISHED", "PUBLISHED");
	}

	@Test
	@DisplayName("UC-RV-01 A3, FR-RP-06: the review of an auto-confirmed transaction has c = 0.8")
	void autoConfirmed() {
		UUID transactionId = completedTransaction(buyer, seller);
		markAutoConfirmed(transactionId);

		assertThat(reviews.submit(buyer, transactionId, fiveStars()).getCFactor()).isEqualByComparingTo("0.800");
	}

	@Test
	@DisplayName("FR-RP-06 reading S4: the same pair within 30 days in another transaction gets c = 0.5")
	void samePair() {
		reviews.submit(buyer, completedTransaction(buyer, seller), fiveStars());

		Review again = reviews.submit(buyer, completedTransaction(buyer, seller), fiveStars());
		Review otherWay = reviews.submit(seller, completedTransaction(seller, buyer), fiveStars());

		assertThat(again.getCFactor()).isEqualByComparingTo("0.500");
		assertThat(otherWay.getCFactor()).isEqualByComparingTo("1.000");
	}

	@Test
	@DisplayName("FR-RP-02, UC E1: the last second of day 14 is accepted, one second later 422 REVIEW_WINDOW_CLOSED")
	void windowBoundary() {
		UUID open = completedTransaction(buyer, seller);
		moveCompletion(open, Duration.ofDays(14).minusSeconds(30));
		UUID closed = completedTransaction(buyer, seller);
		moveCompletion(closed, Duration.ofDays(14).plusSeconds(1));

		assertThat(reviews.submit(buyer, open, fiveStars()).getStatus()).isEqualTo(ReviewStatus.PENDING);
		assertThatThrownBy(() -> reviews.submit(buyer, closed, fiveStars()))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("REVIEW_WINDOW_CLOSED"));
	}

	@Test
	@DisplayName("FR-RP-03, UC E2: a second review of the same transaction is 409 REVIEW_EXISTS")
	void secondReview() {
		UUID transactionId = completedTransaction(buyer, seller);
		reviews.submit(buyer, transactionId, fiveStars());

		assertThatThrownBy(() -> reviews.submit(buyer, transactionId, fiveStars()))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("REVIEW_EXISTS"));
	}

	@Test
	@DisplayName("FR-RP-03: two simultaneous submissions of one reviewer store exactly one review")
	void concurrentSubmissions() throws Exception {
		UUID transactionId = completedTransaction(buyer, seller);
		Callable<String> submit = () -> {
			try {
				reviews.submit(buyer, transactionId, fiveStars());
				return "OK";
			}
			catch (BusinessException ex) {
				return ex.getCode();
			}
		};
		List<String> outcomes = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
			List<Future<String>> futures = pool.invokeAll(List.of(submit, submit));
			for (Future<String> future : futures) {
				outcomes.add(future.get());
			}
		}

		assertThat(outcomes).containsExactlyInAnyOrder("OK", "REVIEW_EXISTS");
		assertThat(reviewStatuses(transactionId)).hasSize(1);
	}

	@Test
	@DisplayName("FR-RP-02, UC E3: a transaction that is not COMPLETED is 409 TX_STATE_CONFLICT")
	void notCompleted() {
		UUID transactionId = acceptedTransaction(buyer, seller);

		assertThatThrownBy(() -> reviews.submit(buyer, transactionId, fiveStars()))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("TX_STATE_CONFLICT"));
	}

	@Test
	@DisplayName("FR-RP-03, UC E4: a stranger or an unknown transaction is 404 TRANSACTION_NOT_FOUND")
	void notAParty() {
		UUID transactionId = completedTransaction(buyer, seller);

		assertThatThrownBy(() -> reviews.submit(UUID.randomUUID(), transactionId, fiveStars()))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("TRANSACTION_NOT_FOUND"));
		assertThatThrownBy(() -> reviews.submit(buyer, UUID.randomUUID(), fiveStars()))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("TRANSACTION_NOT_FOUND"));
	}

	@Test
	@DisplayName("FR-RP-02, UC E5: 5 stars with a negative tag, or a seller tag about a buyer, is 422")
	void tagsOutsideTheBand() {
		UUID transactionId = completedTransaction(buyer, seller);

		assertThatThrownBy(() -> reviews.submit(buyer, transactionId, fiveStars("LATE")))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("VALIDATION_FAILED"));
		assertThatThrownBy(() -> reviews.submit(seller, transactionId, fiveStars("AS_DESCRIBED")))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("VALIDATION_FAILED"));
		assertThat(reviewStatuses(transactionId)).isEmpty();
	}

	@Test
	@DisplayName("FR-RP-04 (D5): the author edits while PENDING; 409 once PUBLISHED; another user's review is 404")
	void edit() {
		UUID transactionId = completedTransaction(buyer, seller);
		Review review = reviews.submit(buyer, transactionId, fiveStars());

		Review edited = reviews.edit(buyer, review.getId(), new ReviewDraft(2, List.of("LATE"), false, "Trễ"),
				review.getVersion());

		assertThat(edited.getStars()).isEqualTo((short) 2);
		assertThatThrownBy(() -> reviews.edit(seller, review.getId(), fiveStars(), edited.getVersion()))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("REVIEW_NOT_FOUND"));
		assertThatThrownBy(() -> reviews.edit(buyer, review.getId(), fiveStars(), 99))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("VERSION_CONFLICT"));

		publicationJob.runAt(Instant.now().plus(Duration.ofDays(3)).plusSeconds(60));

		assertThatThrownBy(() -> reviews.edit(buyer, review.getId(), fiveStars(), edited.getVersion() + 1))
			.satisfies(ex -> assertThat(codeOf(ex)).isEqualTo("INVALID_REVIEW_STATE"));
	}

}

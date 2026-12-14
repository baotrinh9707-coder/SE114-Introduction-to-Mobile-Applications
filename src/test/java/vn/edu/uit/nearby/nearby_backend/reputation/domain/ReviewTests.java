package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.SRS_TIMINGS;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;

/**
 * Every allowed row of {@code tab:sm-review} for R1 and the forbidden ones.
 */
class ReviewTests {

	private static ReviewContent content(int stars, ReviewTag... tags) {
		return new ReviewContent(new StarRating(stars), Set.of(tags), true, new ReviewComment("Tốt"));
	}

	private static Review submitted() {
		ReviewedTrade trade = new ReviewedTrade(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
				TradeSide.BUYER, true, false, NOW.minus(Duration.ofDays(1)), new BigDecimal("0.800"));
		return Review.submit(trade, content(5, TagBandTests.FRIENDLY), NOW, SRS_TIMINGS);
	}

	@Test
	@DisplayName("tab:sm-review (new) -> PENDING; publish_at = created + 3 days (FR-RP-03, FR-RP-04)")
	void submitIsPending() {
		Review review = submitted();

		assertThat(review.getStatus()).isEqualTo(ReviewStatus.PENDING);
		assertThat(review.getPublishAt()).isEqualTo(NOW.plus(Duration.ofDays(3)));
		assertThat(review.getCFactor()).isEqualByComparingTo("0.8");
		assertThat(review.isAutoConfirmed()).isTrue();
		assertThat(review.getReviewerRole()).isEqualTo(TradeSide.BUYER);
		assertThat(review.sortedTags()).containsExactly(TagBandTests.FRIENDLY);
		assertThat(review.getComment()).isEqualTo("Tốt");
		assertThat(review.isWouldTradeAgain()).isTrue();
	}

	@Test
	@DisplayName("tab:sm-review PENDING -> edit -> PENDING (FR-RP-04)")
	void editWhilePending() {
		Review review = submitted();

		review.edit(content(2, TagBandTests.LATE), 0, NOW.plusSeconds(60));

		assertThat(review.getStatus()).isEqualTo(ReviewStatus.PENDING);
		assertThat(review.getStars()).isEqualTo((short) 2);
		assertThat(review.sortedTags()).containsExactly(TagBandTests.LATE);
	}

	@Test
	@DisplayName("FR-RP-04: editing a PUBLISHED review is 409 INVALID_REVIEW_STATE; a stale version 409 VERSION_CONFLICT")
	void editAfterPublishIsConflict() {
		Review review = submitted();
		assertThatThrownBy(() -> review.edit(content(4), 7, NOW)).isInstanceOf(ConflictException.class)
			.extracting(ex -> ((BusinessException) ex).getCode())
			.isEqualTo("VERSION_CONFLICT");

		review.publish(NOW);

		assertThatThrownBy(() -> review.edit(content(4), 0, NOW)).isInstanceOf(ConflictException.class)
			.extracting(ex -> ((BusinessException) ex).getCode())
			.isEqualTo("INVALID_REVIEW_STATE");
	}

	@Test
	@DisplayName("tab:sm-review PENDING -> PUBLISHED by UC-SY-04; a second publication changes nothing")
	void publishOnce() {
		Review review = submitted();
		assertThat(review.isDueForPublicationAt(NOW.plus(Duration.ofDays(3)).minusSeconds(1))).isFalse();
		assertThat(review.isDueForPublicationAt(NOW.plus(Duration.ofDays(3)))).isTrue();

		assertThat(review.publish(NOW.plus(Duration.ofDays(3)))).isTrue();
		assertThat(review.publish(NOW.plus(Duration.ofDays(4)))).isFalse();

		assertThat(review.isPublished()).isTrue();
		assertThat(review.getPublishedAt()).isEqualTo(NOW.plus(Duration.ofDays(3)));
		assertThat(review.isDueForPublicationAt(NOW.plus(Duration.ofDays(5)))).isFalse();
	}

	@Test
	@DisplayName("tab:sm-review PUBLISHED -> HIDDEN (FR-RP-11); HIDDEN is terminal")
	void hideIsTerminal() {
		Review review = submitted();
		review.publish(NOW);

		assertThat(review.hide("x".repeat(250), NOW)).isTrue();
		assertThat(review.hide("again", NOW)).isFalse();
		assertThat(review.publish(NOW)).isFalse();

		assertThat(review.getStatus()).isEqualTo(ReviewStatus.HIDDEN);
		assertThat(review.getHiddenReason()).hasSize(Review.MAX_HIDDEN_REASON_CHARS);
		assertThatThrownBy(() -> review.edit(content(4), review.getVersion(), NOW))
			.isInstanceOf(ConflictException.class);
	}

	@Test
	@DisplayName("a PENDING review may be hidden too (moderator, plan ReviewModeration.hide)")
	void hidePending() {
		Review review = submitted();

		assertThat(review.hide("spam", NOW)).isTrue();
		assertThat(review.isDueForPublicationAt(NOW.plus(Duration.ofDays(10)))).isFalse();
	}

}

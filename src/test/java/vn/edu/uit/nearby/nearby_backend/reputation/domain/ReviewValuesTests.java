package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.edu.uit.nearby.nearby_backend.reputation.domain.ReputationFixtures.NOW;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

class ReviewValuesTests {

	@ParameterizedTest(name = "FR-RP-02: {0} stars accepted")
	@ValueSource(ints = { 1, 3, 5 })
	void starsInRange(int stars) {
		assertThat(new StarRating(stars).value()).isEqualTo(stars);
	}

	@ParameterizedTest(name = "FR-RP-02: {0} stars rejected with 400 VALIDATION_FAILED")
	@ValueSource(ints = { 0, 6, -1 })
	void starsOutOfRange(int stars) {
		assertThatThrownBy(() -> new StarRating(stars)).isInstanceOf(InvalidRequestException.class)
			.extracting(ex -> ((BusinessException) ex).getCode())
			.isEqualTo("VALIDATION_FAILED");
	}

	@Test
	@DisplayName("FR-RP-07: r = (stars - 1) / 4")
	void normalisesStars() {
		assertThat(new StarRating(1).normalised()).isZero();
		assertThat(new StarRating(2).normalised()).isEqualTo(0.25);
		assertThat(new StarRating(5).normalised()).isEqualTo(1.0);
	}

	@Test
	@DisplayName("FR-RP-02: a comment of 500 characters is accepted, 501 rejected; blank is none")
	void commentLength() {
		assertThat(new ReviewComment("a".repeat(500)).text()).hasSize(500);
		assertThat(new ReviewComment("   ").text()).isNull();
		assertThat(new ReviewComment(null).text()).isNull();
		assertThatThrownBy(() -> new ReviewComment("a".repeat(501))).isInstanceOf(InvalidRequestException.class);
	}

	@Test
	@DisplayName("FR-RP-02, reading S2: the last second of day 14 is open; one second later is closed (422)")
	void reviewWindow() {
		ReviewWindow window = new ReviewWindow(NOW, Duration.ofDays(14));
		Instant lastSecond = NOW.plus(Duration.ofDays(14));

		assertThat(window.isOpenAt(lastSecond)).isTrue();
		assertThat(window.isOpenAt(lastSecond.plusSeconds(1))).isFalse();
		window.requireOpenAt(lastSecond);
		assertThatThrownBy(() -> window.requireOpenAt(lastSecond.plusSeconds(1)))
			.isInstanceOf(UnprocessableRequestException.class)
			.extracting(ex -> ((BusinessException) ex).getCode())
			.isEqualTo("REVIEW_WINDOW_CLOSED");
	}

	@Test
	@DisplayName("UC-RV-01 step 2: days left count a started day; 0 once closed")
	void daysLeft() {
		ReviewWindow window = new ReviewWindow(NOW, Duration.ofDays(14));

		assertThat(window.daysLeftAt(NOW)).isEqualTo(14);
		assertThat(window.daysLeftAt(NOW.plusSeconds(1))).isEqualTo(14);
		assertThat(window.daysLeftAt(NOW.plus(Duration.ofDays(13)).plusSeconds(1))).isEqualTo(1);
		assertThat(window.daysLeftAt(NOW.plus(Duration.ofDays(14)))).isZero();
		assertThat(window.daysLeftAt(NOW.plus(Duration.ofDays(15)))).isZero();
		assertThat(window.closesAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
	}

	@Test
	void penaltyPointsFollowFrRp07() {
		assertThat(new PenaltyCounts(1, 1, 1).points(5, 2)).isEqualTo(9);
		assertThat(PenaltyCounts.NONE.points(5, 2)).isZero();
		assertThatThrownBy(() -> new PenaltyCounts(-1, 0, 0)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void tradeSidesAndAudiences() {
		assertThat(TradeSide.BUYER.other()).isEqualTo(TradeSide.SELLER);
		assertThat(TradeSide.SELLER.other()).isEqualTo(TradeSide.BUYER);
		assertThat(TagAudience.BOTH.fits(TradeSide.BUYER)).isTrue();
		assertThat(TagAudience.SELLER.fits(TradeSide.BUYER)).isFalse();
		assertThat(TagAudience.SELLER.fits(TradeSide.SELLER)).isTrue();
		assertThat(new CompletedTrades(2, 3).total()).isEqualTo(5);
	}

}

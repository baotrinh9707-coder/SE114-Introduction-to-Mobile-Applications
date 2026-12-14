package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.shared.error.BusinessException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;

class TagBandTests {

	static final ReviewTag FRIENDLY = new ReviewTag((short) 1, "FRIENDLY", TagPolarity.POSITIVE, TagAudience.BOTH,
			true);

	static final ReviewTag AS_DESCRIBED = new ReviewTag((short) 3, "AS_DESCRIBED", TagPolarity.POSITIVE,
			TagAudience.SELLER, true);

	static final ReviewTag LATE = new ReviewTag((short) 6, "LATE", TagPolarity.NEGATIVE, TagAudience.BOTH, true);

	static final ReviewTag RETIRED = new ReviewTag((short) 10, "RETIRED", TagPolarity.POSITIVE, TagAudience.BOTH,
			false);

	static final Map<String, ReviewTag> CATALOGUE = Map.of("FRIENDLY", FRIENDLY, "AS_DESCRIBED", AS_DESCRIBED, "LATE",
			LATE, "RETIRED", RETIRED);

	@Test
	@DisplayName("FR-RP-02: 5 stars with a negative tag is rejected with 422 VALIDATION_FAILED on tagCodes")
	void fiveStarsWithNegativeTag() {
		assertThatThrownBy(() -> TagBand.select(List.of("LATE"), CATALOGUE, new StarRating(5), TradeSide.SELLER))
			.isInstanceOf(UnprocessableRequestException.class)
			.satisfies(ex -> {
				BusinessException business = (BusinessException) ex;
				assertThat(business.getCode()).isEqualTo("VALIDATION_FAILED");
				assertThat(business.getProperties().get("errors").toString()).contains("tagCodes");
			});
	}

	@Test
	@DisplayName("FR-RP-02: 1 star with a positive tag is rejected")
	void oneStarWithPositiveTag() {
		assertThatThrownBy(() -> TagBand.select(List.of("FRIENDLY"), CATALOGUE, new StarRating(1), TradeSide.SELLER))
			.isInstanceOf(UnprocessableRequestException.class);
	}

	@Test
	@DisplayName("FR-RP-02: 3 stars take positive and negative tags")
	void threeStarsTakeBoth() {
		assertThat(TagBand.select(List.of("FRIENDLY", "LATE"), CATALOGUE, new StarRating(3), TradeSide.BUYER))
			.containsExactly(FRIENDLY, LATE);
	}

	@Test
	@DisplayName("reading S3: a SELLER-only tag on a buyer is rejected; on a seller accepted")
	void roleFit() {
		assertThatThrownBy(() -> TagBand.select(List.of("AS_DESCRIBED"), CATALOGUE, new StarRating(5), TradeSide.BUYER))
			.isInstanceOf(UnprocessableRequestException.class);
		assertThat(TagBand.select(List.of("AS_DESCRIBED"), CATALOGUE, new StarRating(5), TradeSide.SELLER))
			.containsExactly(AS_DESCRIBED);
	}

	@Test
	@DisplayName("reading S3: unknown or inactive tags are rejected; no tag and duplicates are fine")
	void unknownInactiveEmptyAndDuplicates() {
		assertThatThrownBy(() -> TagBand.select(List.of("NOPE"), CATALOGUE, new StarRating(5), TradeSide.SELLER))
			.isInstanceOf(UnprocessableRequestException.class);
		assertThatThrownBy(() -> TagBand.select(List.of("RETIRED"), CATALOGUE, new StarRating(5), TradeSide.SELLER))
			.isInstanceOf(UnprocessableRequestException.class);
		assertThat(TagBand.select(List.of(), CATALOGUE, new StarRating(4), TradeSide.SELLER)).isEmpty();
		assertThat(TagBand.select(List.of("FRIENDLY", "FRIENDLY"), CATALOGUE, new StarRating(4), TradeSide.SELLER))
			.hasSize(1);
	}

}

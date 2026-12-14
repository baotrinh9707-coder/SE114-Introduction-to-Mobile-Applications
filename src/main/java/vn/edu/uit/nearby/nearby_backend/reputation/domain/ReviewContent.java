package vn.edu.uit.nearby.nearby_backend.reputation.domain;

import java.util.Set;

/**
 * What the reviewer writes on A26 (UC-RV-01 steps 3-5), already validated.
 */
public record ReviewContent(StarRating stars, Set<ReviewTag> tags, boolean wouldTradeAgain, ReviewComment comment) {

	public ReviewContent {
		tags = Set.copyOf(tags);
	}

}

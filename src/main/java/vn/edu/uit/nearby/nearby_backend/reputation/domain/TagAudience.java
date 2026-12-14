package vn.edu.uit.nearby.nearby_backend.reputation.domain;

/**
 * {@code review_tags.applies_to}: the role of the reviewee a tag fits.
 */
public enum TagAudience {

	BUYER, SELLER, BOTH;

	public boolean fits(TradeSide reviewee) {
		return this == BOTH || name().equals(reviewee.name());
	}

}

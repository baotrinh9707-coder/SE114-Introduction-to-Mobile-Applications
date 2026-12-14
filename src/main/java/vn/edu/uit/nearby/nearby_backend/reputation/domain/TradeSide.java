package vn.edu.uit.nearby.nearby_backend.reputation.domain;

/**
 * The side of a party in the reviewed transaction ({@code reviews.reviewer_role}).
 */
public enum TradeSide {

	BUYER, SELLER;

	public TradeSide other() {
		return this == BUYER ? SELLER : BUYER;
	}

}

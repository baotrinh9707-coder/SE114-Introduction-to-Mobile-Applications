package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

/**
 * {@code disputes.type} (FR-MD-07).
 */
public enum DisputeType {

	TRANSACTION, REVIEW, NO_SHOW, PAYMENT;

	/**
	 * Money may be at stake: a refund or a release can settle it (plan R19).
	 */
	public boolean involvesMoney() {
		return this != REVIEW;
	}

}

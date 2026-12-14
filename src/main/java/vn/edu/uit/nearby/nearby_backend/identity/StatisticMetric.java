package vn.edu.uit.nearby.nearby_backend.identity;

/**
 * The figures of the W02 dashboard (FR-AD-04) and the module that owns each one (register
 * AD-W1).
 */
public enum StatisticMetric {

	/** Distinct end users active in the bucket (DAU for a day); identity. */
	ACTIVE_USERS,

	/** End-user accounts created; identity. */
	NEW_USERS,

	/** Listings created; listing. */
	NEW_LISTINGS,

	/** Transactions created, by their current status; transaction. */
	TRANSACTIONS_BY_STATUS,

	/**
	 * Agreed price of the transactions completed, VND, by payment method; transaction.
	 */
	GMV_BY_PAYMENT_METHOD,

	/** Area verification attempts by result (ACCEPTED, REJECTED); areaverification. */
	AREA_VERIFICATIONS_BY_RESULT,

	/** Reports filed; moderation (register AD-W1, closed). */
	REPORTS

}

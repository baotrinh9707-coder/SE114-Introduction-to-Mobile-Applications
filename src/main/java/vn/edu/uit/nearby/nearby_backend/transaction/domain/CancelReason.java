package vn.edu.uit.nearby.nearby_backend.transaction.domain;

/**
 * Cancellation reason codes (FR-TX-10, {@code transactions.cancel_reason_code}).
 * BUYER_DENIED is set only by the system when the buyer denies a marked sale; a user
 * never picks it.
 */
public enum CancelReason {

	CHANGED_MIND, ITEM_UNAVAILABLE, PRICE_DISAGREEMENT, COUNTERPART_NO_SHOW, BUYER_DENIED, OTHER;

	public boolean isUserSelectable() {
		return this != BUYER_DENIED;
	}

}

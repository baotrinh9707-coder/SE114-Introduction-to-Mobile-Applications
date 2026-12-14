package vn.edu.uit.nearby.nearby_backend.reputation.domain;

/**
 * {@code tab:sm-review}. R1 submits into PENDING; PENDING_MODERATION is the R2
 * banned-word path (register RP-W7). HIDDEN is terminal.
 */
public enum ReviewStatus {

	PENDING, PENDING_MODERATION, PUBLISHED, HIDDEN;

	public boolean isEditable() {
		return this == PENDING;
	}

	public boolean canPublish() {
		return this == PENDING;
	}

	public boolean canHide() {
		return this != HIDDEN;
	}

}

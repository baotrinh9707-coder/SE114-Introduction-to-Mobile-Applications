package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

/**
 * {@code disputes.resolution_actions} (FR-MD-07, UC-AD-06 step 7). REFUND and RELEASE
 * move money and need a Finance approval by another person (plan D7, R13).
 */
public enum DisputeAction {

	REFUND, RELEASE, RESTORE_SCORE, HIDE_REVIEW, APPLY_PENALTY;

	public boolean movesMoney() {
		return this == REFUND || this == RELEASE;
	}

}

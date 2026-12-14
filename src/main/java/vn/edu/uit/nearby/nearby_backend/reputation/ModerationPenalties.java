package vn.edu.uit.nearby.nearby_backend.reputation;

import java.util.UUID;

/**
 * The reputation side of moderation decisions (FR-MD-03, FR-MD-07, FR-RP-07, FR-RP-11,
 * BR-13; registers RP-W2, RP-W3, MD-W1). Every method is idempotent, recomputes the
 * affected users at once and joins the caller's database transaction.
 */
public interface ModerationPenalties {

	/**
	 * FR-MD-03: −5 exactly once per upheld report.
	 */
	void applyReportPenalty(UUID reportId, UUID userId);

	/**
	 * A dispute overturned the report: its penalty no longer counts (FR-RP-11).
	 */
	void reverseReportPenalty(UUID reportId, String reason);

	/**
	 * FR-MD-07: an open dispute freezes the reputation effect of its transaction: its
	 * reviews and penalties do not count until {@link #unfreeze} (reading S14).
	 */
	void freeze(UUID disputeId, UUID transactionId);

	/**
	 * The dispute was withdrawn or resolved: the frozen reviews and penalties count again
	 * unless they were hidden or reversed meanwhile.
	 */
	void unfreeze(UUID disputeId, UUID transactionId);

	/**
	 * UC-AD-06 A1/A2, "khôi phục điểm": the no-show or late-cancellation penalties of the
	 * transaction never count again ({@code disputes.reputation_reversed} is
	 * Moderation's).
	 * @param kind NO_SHOW or LATE_CANCEL
	 */
	void reverse(UUID transactionId, PenaltyKind kind);

}

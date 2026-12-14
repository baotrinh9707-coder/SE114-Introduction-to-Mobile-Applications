package vn.edu.uit.nearby.nearby_backend.moderation.domain.dispute;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The dispute rows of {@code tab:sm-moderation}: claimed, then resolved (with a Finance
 * approval when money moves), or withdrawn by its opener while still OPEN.
 */
public enum DisputeStatus {

	OPEN, IN_REVIEW, RESOLVED_UPHELD, RESOLVED_REJECTED, WITHDRAWN;

	private static final Map<DisputeStatus, Set<DisputeStatus>> NEXT = Map.of(OPEN, EnumSet.of(IN_REVIEW, WITHDRAWN),
			IN_REVIEW, EnumSet.of(RESOLVED_UPHELD, RESOLVED_REJECTED));

	public boolean canMoveTo(DisputeStatus target) {
		return NEXT.getOrDefault(this, Set.of()).contains(target);
	}

	/**
	 * OPEN and IN_REVIEW freeze payouts and related penalties (FR-MD-07); one per object
	 * (plan R11).
	 */
	public boolean isOpen() {
		return this == OPEN || this == IN_REVIEW;
	}

}

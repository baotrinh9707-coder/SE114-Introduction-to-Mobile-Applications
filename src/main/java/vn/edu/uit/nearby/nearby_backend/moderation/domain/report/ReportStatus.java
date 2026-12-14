package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The report rows of {@code tab:sm-moderation}: a moderator claims an OPEN report and
 * decides it; an OPEN report whose target was deleted is dismissed by the system.
 */
public enum ReportStatus {

	OPEN, IN_REVIEW, UPHELD, DISMISSED;

	private static final Map<ReportStatus, Set<ReportStatus>> NEXT = Map.of(OPEN, EnumSet.of(IN_REVIEW, DISMISSED),
			IN_REVIEW, EnumSet.of(UPHELD, DISMISSED));

	public boolean canMoveTo(ReportStatus target) {
		return NEXT.getOrDefault(this, Set.of()).contains(target);
	}

	public boolean isDecided() {
		return this == UPHELD || this == DISMISSED;
	}

}

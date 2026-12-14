package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.UUID;

/**
 * The resolved target of a report and its snapshot, already written as a JSON object by
 * the caller (plan R2).
 */
public record ReportTarget(ReportTargetType type, String targetId, UUID targetUserId, String snapshotJson) {

	public static final int MAX_TARGET_ID_LENGTH = 40;

	public ReportTarget {
		if (targetId.isBlank() || targetId.length() > MAX_TARGET_ID_LENGTH) {
			throw new IllegalArgumentException("Invalid target id: " + targetId);
		}
	}

	public static ReportTarget of(TargetSnapshot snapshot, String snapshotJson) {
		return new ReportTarget(snapshot.targetType(), snapshot.targetId(), snapshot.targetUserId(), snapshotJson);
	}

}

package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.Map;
import java.util.UUID;

/**
 * A reported user (A11): the public profile name at the time of the report.
 */
public record UserTargetSnapshot(UUID userId, String displayName) implements TargetSnapshot {

	@Override
	public ReportTargetType targetType() {
		return ReportTargetType.USER;
	}

	@Override
	public String targetId() {
		return userId.toString();
	}

	@Override
	public UUID targetUserId() {
		return userId;
	}

	@Override
	public Map<String, Object> toDocument() {
		return Map.of("targetType", targetType().name(), "userId", targetId(), "displayName", displayName);
	}

}

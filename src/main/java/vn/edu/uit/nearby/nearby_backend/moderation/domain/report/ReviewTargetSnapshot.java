package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * A reported review (A11): its stars, comment and status at the time of the report.
 */
public record ReviewTargetSnapshot(UUID reviewId, UUID authorId, int stars, @Nullable String comment,
		String status) implements TargetSnapshot {

	@Override
	public ReportTargetType targetType() {
		return ReportTargetType.REVIEW;
	}

	@Override
	public String targetId() {
		return reviewId.toString();
	}

	@Override
	public UUID targetUserId() {
		return authorId;
	}

	@Override
	public Map<String, Object> toDocument() {
		Map<String, Object> document = new LinkedHashMap<>();
		document.put("targetType", targetType().name());
		document.put("reviewId", targetId());
		document.put("authorId", authorId.toString());
		document.put("stars", stars);
		document.put("comment", comment);
		document.put("status", status);
		return document;
	}

}

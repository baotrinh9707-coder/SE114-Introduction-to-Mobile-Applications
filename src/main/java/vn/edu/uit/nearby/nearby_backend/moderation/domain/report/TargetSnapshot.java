package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.util.Map;
import java.util.UUID;

/**
 * The evidence kept in {@code reports.target_snapshot}: the target as the reporter saw
 * it, kept when the target is later edited or deleted (FR-MD-01). It describes the target
 * only and never holds anything about the reporter (FR-MD-01 acceptance, plan R3).
 */
public sealed interface TargetSnapshot
		permits ListingTargetSnapshot, UserTargetSnapshot, MessageTargetSnapshot, ReviewTargetSnapshot {

	ReportTargetType targetType();

	/**
	 * {@code reports.target_id}: the UUID text, or the number of a message.
	 */
	String targetId();

	/**
	 * {@code reports.target_user_id}: the owner or author, who is penalised if the report
	 * is upheld (BR-01).
	 */
	UUID targetUserId();

	/**
	 * The JSON object to store: plain strings, numbers, booleans, lists and maps.
	 */
	Map<String, Object> toDocument();

}

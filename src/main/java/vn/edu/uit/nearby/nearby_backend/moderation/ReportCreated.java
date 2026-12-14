package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.UUID;

/**
 * A user reported a listing, user, message or review (UC-SP-01 step 8, appB). It never
 * names the reporter to anyone but moderators (FR-MD-01).
 *
 * @param targetType LISTING, USER, MESSAGE or REVIEW
 * @param targetId the target's id as text (a message id is a number)
 */
public record ReportCreated(UUID reportId, String targetType, String targetId, UUID targetUserId, Instant occurredAt) {

}

package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.UUID;

/**
 * A moderator dismissed a report, or the system did because its target was deleted
 * (UC-AD-02 step 7 and A2). The reporter gets the result (FR-MD-02, plan R7).
 *
 * @param bySystem true when the target was deleted
 */
public record ReportDismissed(UUID reportId, UUID reporterId, String targetType, boolean bySystem, Instant occurredAt) {

}

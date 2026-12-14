package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.UUID;

/**
 * A moderator upheld a report (UC-AD-02 step 7, appB). The reporter gets the result
 * (FR-MD-02); the −5 of FR-MD-03 is applied once for it.
 *
 * @param action NONE, REMOVE_LISTING, HIDE_REVIEW, WARN, SUSPEND or BAN
 */
public record ReportUpheld(UUID reportId, UUID reporterId, String targetType, UUID targetUserId, String action,
		Instant occurredAt) {

}

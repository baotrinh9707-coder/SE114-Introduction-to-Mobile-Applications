package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * A moderator issued a sanction (UC-AD-04). For a SUSPENSION or PERMANENT_BAN identity
 * also publishes {@code UserSanctioned}; a WARNING changes no account and is announced
 * only here (plan R7, R8).
 *
 * @param type WARNING, SUSPENSION or PERMANENT_BAN
 * @param endsAt the end of a suspension, null otherwise
 */
public record SanctionIssued(UUID sanctionId, UUID userId, String type, String reason, @Nullable Instant endsAt,
		Instant occurredAt) {

}

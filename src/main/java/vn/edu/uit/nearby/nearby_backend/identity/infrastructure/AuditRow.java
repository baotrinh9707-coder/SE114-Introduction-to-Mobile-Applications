package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * One {@code audit_log} row; {@code before} and {@code after} are JSON text.
 *
 * @param id null before the row is stored
 */
public record AuditRow(@Nullable Long id, Instant createdAt, @Nullable UUID actorId, @Nullable String actorRoles,
		String action, String targetType, String targetId, @Nullable String before, @Nullable String after,
		@Nullable String reason, @Nullable String ip, @Nullable String userAgent, @Nullable String requestId) {

}

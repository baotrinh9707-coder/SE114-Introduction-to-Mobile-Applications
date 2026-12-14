package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

public record AuditEntryView(long id, Instant createdAt, @Nullable UUID actorId, @Nullable String actorName,
		@Nullable String actorRoles, String action, String targetType, String targetId,
		@Nullable Map<String, Object> before, @Nullable Map<String, Object> after, @Nullable String reason,
		@Nullable String ip, @Nullable String userAgent, @Nullable String requestId) {

}

package vn.edu.uit.nearby.nearby_backend.identity.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * Search criteria of W15 (FR-AD-03: "theo người, hành động, đối tượng, khoảng thời
 * gian"); every field is optional. {@code from} is inclusive, {@code to} exclusive.
 */
public record AuditLogFilter(@Nullable UUID actorId, @Nullable String action, @Nullable String targetType,
		@Nullable String targetId, @Nullable Instant from, @Nullable Instant to) {

}

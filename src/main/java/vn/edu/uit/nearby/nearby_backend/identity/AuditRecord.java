package vn.edu.uit.nearby.nearby_backend.identity;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * One admin action for {@link AdminAudit}, shaped like a row of {@code audit_log} (ch4
 * data dictionary). The writer adds the time, the actor's roles, IP, user agent and
 * request id.
 *
 * @param actorId the admin, null for a SYSTEM action
 * @param action for example {@code REPORT_UPHELD}, {@code PAYOUT_MARKED_PAID}; at most 50
 * characters
 * @param targetType the table or aggregate, at most 30 characters
 * @param targetId the target's id as text, at most 40 characters
 * @param before the changed fields before the action, or null
 * @param after the changed fields after the action, or null
 * @param reason the reason the admin typed, at most 500 characters, or null
 */
public record AuditRecord(@Nullable UUID actorId, String action, String targetType, String targetId,
		@Nullable Map<String, ?> before, @Nullable Map<String, ?> after, @Nullable String reason) {

	private static final int MAX_ACTION = 50;

	private static final int MAX_TARGET_TYPE = 30;

	private static final int MAX_TARGET_ID = 40;

	private static final int MAX_REASON = 500;

	public AuditRecord {
		requireText(action, MAX_ACTION, "action");
		requireText(targetType, MAX_TARGET_TYPE, "targetType");
		requireText(targetId, MAX_TARGET_ID, "targetId");
		if (reason != null && reason.length() > MAX_REASON) {
			throw new IllegalArgumentException("reason is longer than " + MAX_REASON + " characters");
		}
		before = before == null ? null : Map.copyOf(before);
		after = after == null ? null : Map.copyOf(after);
	}

	/**
	 * An action without before/after values or reason; add them with the {@code with*}
	 * methods.
	 */
	public static AuditRecord of(@Nullable UUID actorId, String action, String targetType, Object targetId) {
		return new AuditRecord(actorId, action, targetType, String.valueOf(targetId), null, null, null);
	}

	public AuditRecord withBefore(Map<String, ?> values) {
		return new AuditRecord(actorId, action, targetType, targetId, values, after, reason);
	}

	public AuditRecord withAfter(Map<String, ?> values) {
		return new AuditRecord(actorId, action, targetType, targetId, before, values, reason);
	}

	public AuditRecord withReason(@Nullable String text) {
		return new AuditRecord(actorId, action, targetType, targetId, before, after, text);
	}

	private static void requireText(String value, int maxLength, String name) {
		Objects.requireNonNull(value, name);
		if (value.isBlank() || value.length() > maxLength) {
			throw new IllegalArgumentException(name + " must have 1 to " + maxLength + " characters");
		}
	}

}

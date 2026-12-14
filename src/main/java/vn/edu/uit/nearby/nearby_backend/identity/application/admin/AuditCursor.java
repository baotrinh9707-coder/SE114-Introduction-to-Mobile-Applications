package vn.edu.uit.nearby.nearby_backend.identity.application.admin;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.identity.infrastructure.AuditLogStore.AuditPosition;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorInstant;
import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage;

/**
 * Cursor of the audit log pages. Audit rows have a numeric id, so the shared cursor (time
 * and UUID) does not fit; the token is the row's time (see {@link CursorInstant}) and its
 * id.
 */
final class AuditCursor {

	private static final String SEPARATOR = "|";

	private AuditCursor() {
	}

	/**
	 * @param fetched rows queried with {@code limit + 1}
	 */
	static CursorPage<AuditEntryView> page(List<AuditEntryView> fetched, int limit) {
		boolean hasMore = fetched.size() > limit;
		List<AuditEntryView> items = hasMore ? fetched.subList(0, limit) : fetched;
		return new CursorPage<>(List.copyOf(items), hasMore ? encode(items.getLast()) : null, hasMore);
	}

	static String encode(AuditEntryView entry) {
		String raw = CursorInstant.format(entry.createdAt()) + SEPARATOR + entry.id();
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * @throws InvalidRequestException {@code INVALID_CURSOR}
	 */
	static Optional<AuditPosition> decode(@Nullable String token) {
		if (token == null || token.isBlank()) {
			return Optional.empty();
		}
		try {
			String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
			int separatorIndex = raw.indexOf(SEPARATOR);
			Instant createdAt = CursorInstant.parse(raw.substring(0, separatorIndex));
			return Optional.of(new AuditPosition(createdAt, Long.parseLong(raw.substring(separatorIndex + 1))));
		}
		catch (IllegalArgumentException | IndexOutOfBoundsException ex) {
			throw new InvalidRequestException(ErrorCodes.INVALID_CURSOR, "The pagination cursor is invalid.");
		}
	}

}

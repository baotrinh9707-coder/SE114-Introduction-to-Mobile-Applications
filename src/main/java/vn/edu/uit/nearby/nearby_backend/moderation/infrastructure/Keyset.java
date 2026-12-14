package vn.edu.uit.nearby.nearby_backend.moderation.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import vn.edu.uit.nearby.nearby_backend.shared.web.CursorPage.Cursor;

/**
 * The (created_at, id) position a keyset page starts after; the first page starts before
 * every row (oldest first) or after every row (newest first).
 */
public record Keyset(Instant at, UUID id) {

	private static final Keyset BEFORE_ALL = new Keyset(Instant.EPOCH, new UUID(0, 0));

	private static final Keyset AFTER_ALL = new Keyset(Instant.parse("9999-12-31T00:00:00Z"), new UUID(-1, -1));

	public static Keyset oldestFirst(@Nullable Cursor cursor) {
		return cursor == null ? BEFORE_ALL : new Keyset(cursor.createdAt(), cursor.id());
	}

	public static Keyset newestFirst(@Nullable Cursor cursor) {
		return cursor == null ? AFTER_ALL : new Keyset(cursor.createdAt(), cursor.id());
	}

}

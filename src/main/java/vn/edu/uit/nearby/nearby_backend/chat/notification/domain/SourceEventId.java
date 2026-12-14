package vn.edu.uit.nearby.nearby_backend.chat.notification.domain;

import java.util.UUID;

import vn.edu.uit.nearby.nearby_backend.shared.event.EventIds;

/**
 * The dedup key of a notification (FR-NT-04, plan DEC-CH-5): a name-based UUID (version
 * 5) of the event type and the fields that identify the event, such as
 * {@code AreaExpiring:{areaId}:{expiresAt}}. Today's events carry no id of their own, and
 * the same event always gives the same id, so a replay from the outbox creates nothing.
 * The algorithm lives in {@link EventIds}, shared with Reputation (reputation plan D8).
 */
public final class SourceEventId {

	private SourceEventId() {
	}

	public static UUID of(String eventType, Object... identifyingFields) {
		return EventIds.of(eventType, identifyingFields);
	}

	static UUID nameBased(UUID namespace, String name) {
		return EventIds.nameBased(namespace, name);
	}

}

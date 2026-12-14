package vn.edu.uit.nearby.nearby_backend.moderation.domain.report;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * A reported chat message with the messages before it as context (UC-SP-01 A1, FR-CH-12
 * "đính kèm 20 tin trước đó"). The context keeps only whether each line came from the
 * reported user, so the snapshot never names the other member, the reporter (plan R3).
 *
 * @param previous the messages before the reported one, oldest first; only the last
 * {@value #MAX_PREVIOUS} are kept
 */
public record MessageTargetSnapshot(SnapshotMessage message, UUID listingId,
		List<SnapshotMessage> previous) implements TargetSnapshot {

	public static final int MAX_PREVIOUS = 20;

	public MessageTargetSnapshot {
		if (message.senderId() == null) {
			throw new IllegalArgumentException("A SYSTEM message has no author to report.");
		}
		previous = List.copyOf(previous.subList(Math.max(0, previous.size() - MAX_PREVIOUS), previous.size()));
	}

	@Override
	public ReportTargetType targetType() {
		return ReportTargetType.MESSAGE;
	}

	@Override
	public String targetId() {
		return Long.toString(message.id());
	}

	@Override
	public UUID targetUserId() {
		return Objects.requireNonNull(message.senderId());
	}

	@Override
	public Map<String, Object> toDocument() {
		Map<String, Object> document = new LinkedHashMap<>();
		document.put("targetType", targetType().name());
		document.put("messageId", message.id());
		document.put("listingId", listingId.toString());
		document.put("authorId", targetUserId().toString());
		document.put("message", lineOf(message));
		document.put("previous", previous.stream().map(this::lineOf).toList());
		return document;
	}

	private Map<String, Object> lineOf(SnapshotMessage line) {
		Map<String, Object> document = new LinkedHashMap<>();
		document.put("id", line.id());
		document.put("fromReportedUser", targetUserId().equals(line.senderId()));
		document.put("type", line.type());
		document.put("summary", line.summary());
		document.put("createdAt", line.createdAt().toString());
		return document;
	}

	/**
	 * @param senderId null for a SYSTEM message
	 * @param summary the text, or a placeholder for an image or a location
	 */
	public record SnapshotMessage(long id, @Nullable UUID senderId, String type, String summary, Instant createdAt) {

	}

}

package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * Implemented by chat (moderation plan D2, register CH-W2): what a report of a chat
 * message needs (FR-CH-12, UC-SP-01 A1): the message and the 20 messages before it as
 * context, shown to the moderator on W03. Chat stays last in the module chain, so
 * moderation defines this and chat answers it.
 */
public interface ReportedMessages {

	/**
	 * FR-CH-12: "Đính kèm 20 tin trước đó làm ngữ cảnh".
	 */
	int CONTEXT_MESSAGES = 20;

	/**
	 * @param reporterId must be a member of the message's conversation
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException
	 * {@code CONVERSATION_NOT_FOUND} for an unknown message or one the reporter cannot
	 * see, so a conversation's existence stays private (FR-ID-18)
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException
	 * {@code SELF_REPORT_NOT_ALLOWED} for the reporter's own message
	 * @throws vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException
	 * {@code VALIDATION_FAILED} for a SYSTEM message, which no user wrote
	 */
	MessageReportContext contextOf(long messageId, UUID reporterId);

	/**
	 * @param reportedUserId the author of the message, the user the report is about
	 * @param previous up to {@value #CONTEXT_MESSAGES} messages before it, oldest first
	 */
	record MessageReportContext(ReportedMessage message, UUID listingId, UUID reportedUserId,
			List<ReportedMessage> previous) {

		public MessageReportContext {
			previous = List.copyOf(previous);
		}

	}

	/**
	 * @param senderId null for a SYSTEM message
	 * @param summary the text of a TEXT or SYSTEM message, otherwise "[Hình ảnh]" or "[Vị
	 * trí]"
	 */
	record ReportedMessage(long id, UUID conversationId, @Nullable UUID senderId, String type, String summary,
			Instant createdAt) {

	}

}

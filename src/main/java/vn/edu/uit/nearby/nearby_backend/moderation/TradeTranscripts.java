package vn.edu.uit.nearby.nearby_backend.moderation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * Implemented by chat (moderation plan D2, register CH-W3): the conversation of the two
 * parties about the disputed listing, for the moderator deciding the dispute (FR-MD-07,
 * W07). Moderation audits every read ({@code DISPUTE_TRANSCRIPT_VIEWED}, plan R14).
 */
public interface TradeTranscripts {

	/**
	 * At most this many messages, the newest ones, oldest first.
	 */
	int MAX_MESSAGES = 500;

	/**
	 * @return empty when the two never talked about the listing
	 */
	List<TranscriptLine> transcriptOf(UUID listingId, UUID buyerId, UUID sellerId);

	/**
	 * @param senderId null for a SYSTEM message
	 * @param summary the text, or "[Hình ảnh]" / "[Vị trí]"
	 */
	record TranscriptLine(long id, @Nullable UUID senderId, String type, String summary, Instant createdAt) {

	}

}

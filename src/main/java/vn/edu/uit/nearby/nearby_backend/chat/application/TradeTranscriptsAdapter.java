package vn.edu.uit.nearby.nearby_backend.chat.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.chat.domain.StoredMessage;
import vn.edu.uit.nearby.nearby_backend.chat.infrastructure.ConversationRepository;
import vn.edu.uit.nearby.nearby_backend.chat.infrastructure.MessageRepository;
import vn.edu.uit.nearby.nearby_backend.moderation.TradeTranscripts;

/**
 * Chat's side of a dispute (FR-MD-07, register CH-W3; moderation plan D2): the
 * conversation of the buyer and the seller about the listing. Moderation audits each
 * read.
 */
@Service
class TradeTranscriptsAdapter implements TradeTranscripts {

	private final ConversationRepository conversations;

	private final MessageRepository messages;

	TradeTranscriptsAdapter(ConversationRepository conversations, MessageRepository messages) {
		this.conversations = conversations;
		this.messages = messages;
	}

	@Override
	@Transactional(readOnly = true)
	public List<TranscriptLine> transcriptOf(UUID listingId, UUID buyerId, UUID sellerId) {
		return conversations.findByListingAndBuyer(listingId, buyerId)
			.filter(conversation -> conversation.isMember(sellerId))
			.map(conversation -> messages.page(conversation.id(), null, null, MAX_MESSAGES)
				.stream()
				.map(TradeTranscriptsAdapter::lineOf)
				.toList())
			.orElse(List.of());
	}

	private static TranscriptLine lineOf(StoredMessage message) {
		return new TranscriptLine(message.id(), message.senderId(), message.type().name(),
				ReportedMessagesAdapter.summaryOf(message), message.createdAt());
	}

}

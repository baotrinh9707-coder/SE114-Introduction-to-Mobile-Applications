package vn.edu.uit.nearby.nearby_backend.chat.application;

import java.util.UUID;

import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.transaction.ChatPartners;

/**
 * Implements the transaction module's {@link ChatPartners} SPI (register CH-W4): a chat
 * partner is a buyer with a conversation about the listing.
 */
@Component
class ChatPartnersAdapter implements ChatPartners {

	private final ConversationService conversations;

	ChatPartnersAdapter(ConversationService conversations) {
		this.conversations = conversations;
	}

	@Override
	public boolean isChatPartner(UUID listingId, UUID buyerId) {
		return conversations.isChatPartner(listingId, buyerId);
	}

}

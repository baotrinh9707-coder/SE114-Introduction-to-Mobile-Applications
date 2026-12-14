package vn.edu.uit.nearby.nearby_backend.transaction;

import java.util.UUID;

/**
 * SPI the chat module implements (register CH-W4): whether the buyer has a conversation
 * with the seller about the listing. Reserving (UC-TX-05) and marking a listing sold
 * (UC-LS-05) need a chat partner ({@code NOT_A_CHAT_PARTNER}).
 */
public interface ChatPartners {

	boolean isChatPartner(UUID listingId, UUID buyerId);

}

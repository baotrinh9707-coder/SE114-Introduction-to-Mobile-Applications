package vn.edu.uit.nearby.nearby_backend.chat.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChatPartnersAdapterTests {

	@Test
	@DisplayName("CH-W4: a chat partner is a buyer with a conversation about the listing")
	void delegatesToTheConversationQuery() {
		ConversationService conversations = mock(ConversationService.class);
		UUID listing = UUID.randomUUID();
		UUID partner = UUID.randomUUID();
		when(conversations.isChatPartner(listing, partner)).thenReturn(true);
		ChatPartnersAdapter adapter = new ChatPartnersAdapter(conversations);

		assertThat(adapter.isChatPartner(listing, partner)).isTrue();
		assertThat(adapter.isChatPartner(listing, UUID.randomUUID())).isFalse();
	}

}

package vn.edu.uit.nearby.nearby_backend.chat.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext;
import vn.edu.uit.nearby.nearby_backend.chat.notification.application.NotificationService.Request;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationContent;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationType;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewPublished;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewWindowOpened;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

class ReviewNotificationsTests {

	private static final Instant AT = Instant.parse("2026-12-01T03:00:00Z");

	private final UUID tx = UUID.randomUUID();

	private final UUID listing = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private final NotificationService service = mock(NotificationService.class);

	private final TradeContext context = mock(TradeContext.class);

	private final ReviewNotifications notifications = new ReviewNotifications(service, context);

	@BeforeEach
	void aCompletedTransaction() {
		when(context.transaction(tx)).thenReturn(Optional.of(new TransactionSnapshot(tx, listing, buyer, seller,
				"COMPLETED", 500_000, 450_000, "CASH", "NONE", false, 3)));
		when(context.listingTitle(any())).thenReturn("Xe đạp");
		when(context.name(buyer)).thenReturn("An");
		when(context.name(seller)).thenReturn("Bình");
	}

	@Test
	@DisplayName("NT-W3, FR-NT-01: the review window invites both parties, each about the other, opening A22")
	void invitesBothParties() {
		notifications.onReviewWindowOpened(new ReviewWindowOpened(tx, listing, buyer, seller, AT));

		ArgumentCaptor<Request> sent = ArgumentCaptor.forClass(Request.class);
		verify(service, times(2)).notify(sent.capture());
		List<Request> requests = sent.getAllValues();
		assertThat(requests).extracting(Request::recipientId).containsExactly(buyer, seller);
		assertThat(requests).allSatisfy(request -> {
			assertThat(request.type()).isEqualTo(NotificationType.REVIEW_INVITE);
			assertThat(request.targetId()).isEqualTo(tx.toString());
		});
		assertThat(requests.getFirst().arguments()).containsEntry("partner", "Bình");
		assertThat(requests.getLast().arguments()).containsEntry("partner", "An");
		assertThat(requests.getFirst().sourceEventId()).isNotEqualTo(requests.getLast().sourceEventId());
	}

	@Test
	@DisplayName("NT-W3, FR-NT-04: a replayed invitation has the same source ids, so nothing is created twice")
	void replayHasTheSameSourceIds() {
		ReviewWindowOpened event = new ReviewWindowOpened(tx, listing, buyer, seller, AT);
		notifications.onReviewWindowOpened(event);
		notifications.onReviewWindowOpened(event);

		ArgumentCaptor<Request> sent = ArgumentCaptor.forClass(Request.class);
		verify(service, times(4)).notify(sent.capture());
		assertThat(sent.getAllValues().get(0).sourceEventId()).isEqualTo(sent.getAllValues().get(2).sourceEventId());
		assertThat(sent.getAllValues().get(1).sourceEventId()).isEqualTo(sent.getAllValues().get(3).sourceEventId());
	}

	@Test
	@DisplayName("NT-W3: a published review notifies only the reviewee, naming the reviewer")
	void publishedNotifiesTheReviewee() {
		UUID review = UUID.randomUUID();

		notifications.onReviewPublished(new ReviewPublished(review, tx, buyer, seller, AT));

		ArgumentCaptor<Request> sent = ArgumentCaptor.forClass(Request.class);
		verify(service).notify(sent.capture());
		assertThat(sent.getValue().recipientId()).isEqualTo(seller);
		assertThat(sent.getValue().type()).isEqualTo(NotificationType.REVIEW_PUBLISHED);
		assertThat(sent.getValue().arguments()).containsEntry("partner", "An").containsEntry("listing", "Xe đạp");
		NotificationContent content = NotificationType.REVIEW_PUBLISHED.render(tx.toString(),
				sent.getValue().arguments());
		assertThat(content.body()).isEqualTo("An đã đánh giá giao dịch \"Xe đạp\".");
	}

	@Test
	void anUnknownTransactionNotifiesNobody() {
		notifications.onReviewPublished(new ReviewPublished(UUID.randomUUID(), UUID.randomUUID(), buyer, seller, AT));

		verifyNoInteractions(service);
	}

}

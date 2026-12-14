package vn.edu.uit.nearby.nearby_backend.chat.notification.application;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext;
import vn.edu.uit.nearby.nearby_backend.chat.notification.application.NotificationService.Request;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationType;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.SourceEventId;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewPublished;
import vn.edu.uit.nearby.nearby_backend.reputation.ReviewWindowOpened;

/**
 * FR-NT-01 review notifications (register NT-W3, reputation plan D9): the invitation to
 * both parties when the review window opens, and the reviewee's notice when a review
 * about them is published. Both open the transaction screen A22, where "Đánh giá" leads
 * to A26. The source id comes from the event, so a replay creates nothing (FR-NT-04).
 */
@Component
class ReviewNotifications {

	private final NotificationService notifications;

	private final TradeContext context;

	ReviewNotifications(NotificationService notifications, TradeContext context) {
		this.notifications = notifications;
		this.context = context;
	}

	@ApplicationModuleListener
	void onReviewWindowOpened(ReviewWindowOpened e) {
		String listing = context.listingTitle(e.listingId());
		notify(e.buyerId(), NotificationType.REVIEW_INVITE, e.transactionId(),
				Map.of("listing", listing, "partner", context.name(e.sellerId())),
				SourceEventId.of(NotificationType.REVIEW_INVITE.name(), e.transactionId(), e.buyerId()));
		notify(e.sellerId(), NotificationType.REVIEW_INVITE, e.transactionId(),
				Map.of("listing", listing, "partner", context.name(e.buyerId())),
				SourceEventId.of(NotificationType.REVIEW_INVITE.name(), e.transactionId(), e.sellerId()));
	}

	@ApplicationModuleListener
	void onReviewPublished(ReviewPublished e) {
		context.transaction(e.transactionId())
			.ifPresent(t -> notify(e.revieweeId(), NotificationType.REVIEW_PUBLISHED, e.transactionId(),
					Map.of("listing", context.listingTitle(t.listingId()), "partner", context.name(e.reviewerId())),
					SourceEventId.of(NotificationType.REVIEW_PUBLISHED.name(), e.reviewId())));
	}

	private void notify(UUID recipient, NotificationType type, UUID transactionId, Map<String, String> arguments,
			UUID sourceEventId) {
		notifications
			.notify(new Request(recipient, type, transactionId.toString(), new HashMap<>(arguments), sourceEventId));
	}

}

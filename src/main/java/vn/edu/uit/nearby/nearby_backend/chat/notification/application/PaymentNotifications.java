package vn.edu.uit.nearby.nearby_backend.chat.notification.application;

import static vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext.price;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext;
import vn.edu.uit.nearby.nearby_backend.chat.notification.application.NotificationService.Request;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationType;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.SourceEventId;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentSucceeded;
import vn.edu.uit.nearby.nearby_backend.payment.PayoutAccountRequired;
import vn.edu.uit.nearby.nearby_backend.payment.PayoutPaid;
import vn.edu.uit.nearby.nearby_backend.payment.RefundCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * FR-NT-01 payment notifications (register row NT-W2): a held Safe Payment to both
 * parties (the seller is told to deliver, FR-PM-04), a completed refund to the buyer
 * (FR-PM-08), a paid payout and a missing payout account to the seller (FR-PM-07). Each
 * opens the transaction screen A22 and is keyed by its event, so a replay creates nothing
 * (FR-NT-04).
 */
@Component
class PaymentNotifications {

	private final NotificationService notifications;

	private final TradeContext context;

	PaymentNotifications(NotificationService notifications, TradeContext context) {
		this.notifications = notifications;
		this.context = context;
	}

	@ApplicationModuleListener
	void onPaymentSucceeded(PaymentSucceeded e) {
		Map<String, String> arguments = arguments(e.transactionId(), e.amount() + e.fee());
		notify(e.buyerId(), NotificationType.PAYMENT_SUCCEEDED, e.transactionId(), e.paymentId(), e.occurredAt(),
				arguments);
		notify(e.sellerId(), NotificationType.PAYMENT_SUCCEEDED, e.transactionId(), e.paymentId(), e.occurredAt(),
				arguments);
	}

	@ApplicationModuleListener
	void onRefundCompleted(RefundCompleted e) {
		notify(e.buyerId(), NotificationType.PAYMENT_REFUNDED, e.transactionId(), e.refundId(), e.occurredAt(),
				arguments(e.transactionId(), e.amount()));
	}

	@ApplicationModuleListener
	void onPayoutPaid(PayoutPaid e) {
		notify(e.sellerId(), NotificationType.PAYOUT_SENT, e.transactionId(), e.payoutId(), e.occurredAt(),
				arguments(e.transactionId(), e.amount()));
	}

	@ApplicationModuleListener
	void onPayoutAccountRequired(PayoutAccountRequired e) {
		notify(e.sellerId(), NotificationType.PAYOUT_ACCOUNT_REQUIRED, e.transactionId(), e.payoutId(), e.occurredAt(),
				arguments(e.transactionId(), e.amount()));
	}

	private Map<String, String> arguments(UUID transactionId, long amount) {
		String listing = context.transaction(transactionId)
			.map(TransactionSnapshot::listingId)
			.map(context::listingTitle)
			.orElse("tin đăng");
		return Map.of("amount", price(amount), "listing", listing);
	}

	private void notify(UUID recipient, NotificationType type, UUID transactionId, UUID eventSubject, Instant at,
			Map<String, String> arguments) {
		notifications.notify(new Request(recipient, type, transactionId.toString(), new HashMap<>(arguments),
				SourceEventId.of(type.name(), eventSubject, recipient, at)));
	}

}

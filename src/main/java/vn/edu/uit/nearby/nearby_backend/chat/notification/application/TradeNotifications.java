package vn.edu.uit.nearby.nearby_backend.chat.notification.application;

import static vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext.price;
import static vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext.time;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext;
import vn.edu.uit.nearby.nearby_backend.chat.notification.application.NotificationService.Request;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationType;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.SourceEventId;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentProposed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentReminderDue;
import vn.edu.uit.nearby.nearby_backend.transaction.HandoverConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowReported;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferCreated;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferRejected;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferWithdrawn;
import vn.edu.uit.nearby.nearby_backend.transaction.ReceiptConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.SaleDenied;
import vn.edu.uit.nearby.nearby_backend.transaction.SaleMarked;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionAccepted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

/**
 * FR-NT-01 TRADE notifications (register row NT-W1): each opens the transaction screen
 * A22. The source event id is derived from the event, so a replay creates nothing
 * (FR-NT-04). A reminder is created only for a meeting still CONFIRMED, because the job
 * skips cancelled ones (FR-NT-01 "huỷ trước giờ nhắc: không nhắc").
 */
@Component
class TradeNotifications {

	private final NotificationService notifications;

	private final TradeContext context;

	TradeNotifications(NotificationService notifications, TradeContext context) {
		this.notifications = notifications;
		this.context = context;
	}

	@ApplicationModuleListener
	void onOfferCreated(OfferCreated e) {
		notify(e.sellerId(), NotificationType.OFFER_RECEIVED, e.transactionId(), e.occurredAt(), Map.of("buyer",
				context.name(e.buyerId()), "price", price(e.price()), "listing", context.listingTitle(e.listingId())));
	}

	/**
	 * An accepted offer or a reservation; a marked sale is announced by
	 * {@link #onSaleMarked}.
	 */
	@ApplicationModuleListener
	void onTransactionAccepted(TransactionAccepted e) {
		NotificationType type = switch (e.origin()) {
			case "OFFER" -> NotificationType.OFFER_ACCEPTED;
			case "RESERVATION" -> NotificationType.RESERVATION_CREATED;
			default -> null;
		};
		if (type != null) {
			notify(e.buyerId(), type, e.transactionId(), e.occurredAt(), Map.of("seller", context.name(e.sellerId()),
					"price", price(e.price()), "listing", context.listingTitle(e.listingId())));
		}
	}

	@ApplicationModuleListener
	void onOfferRejected(OfferRejected e) {
		notify(e.buyerId(), NotificationType.OFFER_REJECTED, e.transactionId(), e.occurredAt(),
				Map.of("seller", context.name(e.sellerId()), "listing", context.listingTitle(e.listingId())));
	}

	@ApplicationModuleListener
	void onOfferWithdrawn(OfferWithdrawn e) {
		notify(e.sellerId(), NotificationType.OFFER_WITHDRAWN, e.transactionId(), e.occurredAt(),
				Map.of("buyer", context.name(e.buyerId()), "listing", context.listingTitle(e.listingId())));
	}

	@ApplicationModuleListener
	void onOfferExpired(OfferExpired e) {
		notifyBoth(e.buyerId(), e.sellerId(), NotificationType.OFFER_EXPIRED, e.transactionId(), e.occurredAt(),
				Map.of("listing", context.listingTitle(e.listingId())));
	}

	@ApplicationModuleListener
	void onSaleMarked(SaleMarked e) {
		notify(e.buyerId(), NotificationType.SALE_MARKED, e.transactionId(), e.occurredAt(),
				Map.of("seller", context.name(e.sellerId()), "listing", context.listingTitle(e.listingId())));
	}

	@ApplicationModuleListener
	void onSaleDenied(SaleDenied e) {
		notify(e.sellerId(), NotificationType.SALE_DENIED, e.transactionId(), e.occurredAt(),
				Map.of("buyer", context.name(e.buyerId()), "listing", context.listingTitle(e.listingId())));
	}

	@ApplicationModuleListener
	void onHandoverConfirmed(HandoverConfirmed e) {
		if (!e.completesTransaction()) {
			notify(e.buyerId(), NotificationType.HANDOVER_CONFIRMED, e.transactionId(), e.occurredAt(),
					Map.of("seller", context.name(e.sellerId()), "listing", context.listingTitle(e.listingId())));
		}
	}

	@ApplicationModuleListener
	void onReceiptConfirmed(ReceiptConfirmed e) {
		if (!e.completesTransaction()) {
			notify(e.sellerId(), NotificationType.RECEIPT_CONFIRMED, e.transactionId(), e.occurredAt(),
					Map.of("buyer", context.name(e.buyerId()), "listing", context.listingTitle(e.listingId())));
		}
	}

	@ApplicationModuleListener
	void onTransactionCompleted(TransactionCompleted e) {
		notifyBoth(e.buyerId(), e.sellerId(), NotificationType.TRANSACTION_COMPLETED, e.transactionId(), e.occurredAt(),
				Map.of("listing", context.listingTitle(e.listingId())));
	}

	/**
	 * The other party, or both when the system cancelled; a denied sale was announced by
	 * {@link #onSaleDenied}.
	 */
	@ApplicationModuleListener
	void onTransactionCancelled(TransactionCancelled e) {
		if ("BUYER_DENIED".equals(e.reasonCode())) {
			return;
		}
		Map<String, String> arguments = Map.of("listing", context.listingTitle(e.listingId()));
		UUID canceller = e.cancelledBy();
		if (canceller == null) {
			notifyBoth(e.buyerId(), e.sellerId(), NotificationType.TRANSACTION_CANCELLED, e.transactionId(),
					e.occurredAt(), arguments);
		}
		else {
			UUID other = canceller.equals(e.buyerId()) ? e.sellerId() : e.buyerId();
			notify(other, NotificationType.TRANSACTION_CANCELLED, e.transactionId(), e.occurredAt(), arguments);
		}
	}

	/**
	 * FR-TX-12: both parties learn that the transaction expired.
	 */
	@ApplicationModuleListener
	void onTransactionExpired(TransactionExpired e) {
		notifyBoth(e.buyerId(), e.sellerId(), NotificationType.TRANSACTION_EXPIRED, e.transactionId(), e.occurredAt(),
				Map.of("listing", context.listingTitle(e.listingId())));
	}

	@ApplicationModuleListener
	void onAppointmentProposed(AppointmentProposed e) {
		context.transaction(e.transactionId())
			.ifPresent(t -> notify(e.counterpartId(), NotificationType.APPOINTMENT_PROPOSED, e.transactionId(),
					e.occurredAt(), Map.of("partner", context.name(e.proposedBy()), "time", time(e.meetAt()), "place",
							e.placeName(), "listing", context.listingTitle(t.listingId()))));
	}

	@ApplicationModuleListener
	void onAppointmentConfirmed(AppointmentConfirmed e) {
		context.transaction(e.transactionId())
			.ifPresent(t -> notify(e.counterpartId(), NotificationType.APPOINTMENT_CONFIRMED, e.transactionId(),
					e.occurredAt(), Map.of("time", time(e.meetAt()), "listing", context.listingTitle(t.listingId()))));
	}

	/**
	 * Only a cancellation by a party; the end of the transaction is announced on its own.
	 */
	@ApplicationModuleListener
	void onAppointmentCancelled(AppointmentCancelled e) {
		UUID canceller = e.cancelledBy();
		if (canceller == null) {
			return;
		}
		UUID other = canceller.equals(e.buyerId()) ? e.sellerId() : e.buyerId();
		context.transaction(e.transactionId())
			.ifPresent(t -> notify(other, NotificationType.APPOINTMENT_CANCELLED, e.transactionId(), e.occurredAt(),
					Map.of("time", time(e.meetAt()), "listing", context.listingTitle(t.listingId()))));
	}

	/**
	 * UC-SY-06: both parties, once.
	 */
	@ApplicationModuleListener
	void onAppointmentReminderDue(AppointmentReminderDue e) {
		context.transaction(e.transactionId()).map(TransactionSnapshot::listingId).ifPresent(listing -> {
			Map<String, String> arguments = Map.of("time", time(e.meetAt()), "listing", context.listingTitle(listing));
			for (UUID party : List.of(e.buyerId(), e.sellerId())) {
				notify(party, NotificationType.APPOINTMENT_REMINDER, e.transactionId(), e.appointmentId(), arguments);
			}
		});
	}

	/**
	 * The reported party must learn it to contest within 48 hours (FR-TX-11).
	 */
	@ApplicationModuleListener
	void onNoShowReported(NoShowReported e) {
		context.transaction(e.transactionId())
			.ifPresent(t -> notify(e.reportedUserId(), NotificationType.NO_SHOW_REPORTED, e.transactionId(),
					e.occurredAt(), Map.of("partner", context.name(e.reporterId()), "deadline",
							time(e.contestDeadlineAt()), "listing", context.listingTitle(t.listingId()))));
	}

	private void notifyBoth(UUID buyerId, UUID sellerId, NotificationType type, UUID transactionId, Instant at,
			Map<String, String> arguments) {
		notify(buyerId, type, transactionId, at, arguments);
		notify(sellerId, type, transactionId, at, arguments);
	}

	private void notify(UUID recipient, NotificationType type, UUID transactionId, Instant at,
			Map<String, String> arguments) {
		notifications.notify(new Request(recipient, type, transactionId.toString(), new HashMap<>(arguments),
				SourceEventId.of(type.name(), transactionId, at)));
	}

	private void notify(UUID recipient, NotificationType type, UUID transactionId, UUID appointmentId,
			Map<String, String> arguments) {
		notifications.notify(new Request(recipient, type, transactionId.toString(), new HashMap<>(arguments),
				SourceEventId.of(type.name(), appointmentId)));
	}

}

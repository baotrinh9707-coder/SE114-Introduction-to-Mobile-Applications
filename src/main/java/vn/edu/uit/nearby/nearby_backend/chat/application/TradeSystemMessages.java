package vn.edu.uit.nearby.nearby_backend.chat.application;

import static vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext.price;
import static vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext.time;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.chat.application.SystemMessagePoster.SystemMessage;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.SourceEventId;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentProposed;
import vn.edu.uit.nearby.nearby_backend.transaction.HandoverConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowConfirmed;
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

/**
 * FR-CH-08 (register rows CH-W1, CH-W5): one system message in the (listing, buyer)
 * conversation per transaction transition of UC-TX-01..10 and per sale marked or denied.
 * An offer opens the conversation when it is the first contact. Where one transition
 * publishes two events (the second confirmation and the completion; a denied sale and its
 * cancellation), only one of them posts. Each message is keyed by its event, so a replay
 * from the outbox posts nothing.
 */
@Component
class TradeSystemMessages {

	private static final Map<String, String> REASONS = Map.of("CHANGED_MIND", "đổi ý", "ITEM_UNAVAILABLE",
			"món hàng không còn", "PRICE_DISAGREEMENT", "không thống nhất được giá", "COUNTERPART_NO_SHOW",
			"bên kia không đến", "OTHER", "lý do khác", "SANCTION", "một bên bị xử lý vi phạm", "LISTING_UNAVAILABLE",
			"tin không còn khả dụng", "ACCEPTED_TTL_WITH_MONEY_HELD", "quá 7 ngày người bán chưa giao hàng");

	private final SystemMessagePoster poster;

	private final TradeContext context;

	TradeSystemMessages(SystemMessagePoster poster, TradeContext context) {
		this.poster = poster;
		this.context = context;
	}

	@ApplicationModuleListener
	void onOfferCreated(OfferCreated e) {
		post(e.listingId(), e.buyerId(), e.sellerId(), "OFFER_CREATED",
				"Người mua đã gửi đề nghị " + price(e.price()) + ".", e.transactionId(), e.occurredAt(),
				Map.of("price", e.price()));
	}

	@ApplicationModuleListener
	void onOfferRejected(OfferRejected e) {
		String cause = e.cause() == null ? "" : e.cause();
		String text = switch (cause) {
			case "" -> "Người bán đã từ chối đề nghị.";
			case "LISTING_TAKEN" -> "Đề nghị đã đóng vì tin đã được giữ chỗ hoặc đã bán.";
			default -> "Đề nghị đã đóng: " + REASONS.getOrDefault(cause, "lý do khác") + ".";
		};
		post(e.listingId(), e.buyerId(), e.sellerId(), "OFFER_REJECTED", text, e.transactionId(), e.occurredAt(),
				Map.of());
	}

	@ApplicationModuleListener
	void onOfferWithdrawn(OfferWithdrawn e) {
		post(e.listingId(), e.buyerId(), e.sellerId(), "OFFER_WITHDRAWN", "Người mua đã rút đề nghị.",
				e.transactionId(), e.occurredAt(), Map.of());
	}

	@ApplicationModuleListener
	void onOfferExpired(OfferExpired e) {
		post(e.listingId(), e.buyerId(), e.sellerId(), "OFFER_EXPIRED", "Đề nghị đã hết hạn sau 48 giờ.",
				e.transactionId(), e.occurredAt(), Map.of());
	}

	/**
	 * A marked sale posts its own message ({@link #onSaleMarked}).
	 */
	@ApplicationModuleListener
	void onTransactionAccepted(TransactionAccepted e) {
		String text = switch (e.origin()) {
			case "OFFER" -> "Người bán đã chấp nhận đề nghị " + price(e.price()) + ".";
			case "RESERVATION" -> "Người bán đã giữ chỗ cho người mua với giá " + price(e.price()) + ".";
			default -> null;
		};
		if (text != null) {
			post(e.listingId(), e.buyerId(), e.sellerId(), "TRANSACTION_ACCEPTED", text, e.transactionId(),
					e.occurredAt(), Map.of("price", e.price(), "origin", e.origin()));
		}
	}

	@ApplicationModuleListener
	void onSaleMarked(SaleMarked e) {
		post(e.listingId(), e.buyerId(), e.sellerId(), "SALE_MARKED",
				"Người bán đã đánh dấu đã bán cho người mua với giá " + price(e.price())
						+ ". Người mua có thể từ chối đến " + time(e.denyUntil()) + ".",
				e.transactionId(), e.occurredAt(), Map.of("price", e.price(), "denyUntil", e.denyUntil().toString()));
	}

	@ApplicationModuleListener
	void onSaleDenied(SaleDenied e) {
		post(e.listingId(), e.buyerId(), e.sellerId(), "SALE_DENIED",
				"Người mua đã từ chối việc đánh dấu đã bán. Tin đã hiển thị trở lại.", e.transactionId(),
				e.occurredAt(), Map.of());
	}

	@ApplicationModuleListener
	void onHandoverConfirmed(HandoverConfirmed e) {
		if (!e.completesTransaction()) {
			post(e.listingId(), e.buyerId(), e.sellerId(), "HANDOVER_CONFIRMED", "Người bán đã xác nhận giao hàng.",
					e.transactionId(), e.occurredAt(), Map.of());
		}
	}

	@ApplicationModuleListener
	void onReceiptConfirmed(ReceiptConfirmed e) {
		if (!e.completesTransaction()) {
			post(e.listingId(), e.buyerId(), e.sellerId(), "RECEIPT_CONFIRMED", "Người mua đã xác nhận nhận hàng.",
					e.transactionId(), e.occurredAt(), Map.of());
		}
	}

	@ApplicationModuleListener
	void onTransactionCompleted(TransactionCompleted e) {
		String text = e.autoConfirmed() ? "Giao dịch tự hoàn tất sau 72 giờ không có phản đối."
				: "Hai bên đã xác nhận. Giao dịch hoàn tất.";
		post(e.listingId(), e.buyerId(), e.sellerId(), "TRANSACTION_COMPLETED", text, e.transactionId(), e.occurredAt(),
				Map.of("autoConfirmed", e.autoConfirmed()));
	}

	/**
	 * A denied sale already posted {@code SALE_DENIED}.
	 */
	@ApplicationModuleListener
	void onTransactionCancelled(TransactionCancelled e) {
		if ("BUYER_DENIED".equals(e.reasonCode())) {
			return;
		}
		String why = REASONS.getOrDefault(e.cause() != null ? e.cause() : e.reasonCode(), "lý do khác");
		String who = e.cancelledBy() == null ? "Hệ thống đã huỷ giao dịch"
				: e.cancelledBy().equals(e.buyerId()) ? "Người mua đã huỷ giao dịch" : "Người bán đã huỷ giao dịch";
		post(e.listingId(), e.buyerId(), e.sellerId(), "TRANSACTION_CANCELLED", who + " (" + why + ").",
				e.transactionId(), e.occurredAt(), Map.of("reasonCode", e.reasonCode()));
	}

	@ApplicationModuleListener
	void onTransactionExpired(TransactionExpired e) {
		post(e.listingId(), e.buyerId(), e.sellerId(), "TRANSACTION_EXPIRED",
				"Giao dịch đã hết hạn vì 7 ngày chưa bên nào xác nhận. Tin đã hiển thị trở lại.", e.transactionId(),
				e.occurredAt(), Map.of());
	}

	@ApplicationModuleListener
	void onAppointmentProposed(AppointmentProposed e) {
		postForAppointment(e.transactionId(), "APPOINTMENT_PROPOSED",
				"Đề xuất gặp lúc " + time(e.meetAt()) + " tại " + e.placeName() + ".", e.appointmentId(),
				e.occurredAt());
	}

	@ApplicationModuleListener
	void onAppointmentConfirmed(AppointmentConfirmed e) {
		postForAppointment(e.transactionId(), "APPOINTMENT_CONFIRMED",
				"Đã xác nhận lịch hẹn lúc " + time(e.meetAt()) + " tại " + e.placeName() + ".", e.appointmentId(),
				e.occurredAt());
	}

	/**
	 * A meeting cancelled because the transaction ended is covered by the transaction's
	 * own message.
	 */
	@ApplicationModuleListener
	void onAppointmentCancelled(AppointmentCancelled e) {
		if (e.cancelledBy() != null) {
			postForAppointment(e.transactionId(), "APPOINTMENT_CANCELLED",
					"Lịch hẹn lúc " + time(e.meetAt()) + " đã bị huỷ.", e.appointmentId(), e.occurredAt());
		}
	}

	@ApplicationModuleListener
	void onNoShowReported(NoShowReported e) {
		postForAppointment(e.transactionId(), "NO_SHOW_REPORTED",
				"Một bên đã báo vắng mặt ở buổi hẹn. Bên bị báo có thể phản đối đến " + time(e.contestDeadlineAt())
						+ ".",
				e.appointmentId(), e.occurredAt());
	}

	@ApplicationModuleListener
	void onNoShowConfirmed(NoShowConfirmed e) {
		postForAppointment(e.transactionId(), "NO_SHOW_CONFIRMED",
				"Báo vắng mặt đã được xác nhận vì không có phản đối trong 48 giờ.", e.appointmentId(), e.occurredAt());
	}

	private void postForAppointment(UUID transactionId, String kind, String text, UUID appointmentId,
			Instant occurredAt) {
		context.transaction(transactionId)
			.ifPresent(t -> poster.post(new SystemMessage(t.listingId(), t.buyerId(), t.sellerId(), kind, text,
					Map.of("transactionId", transactionId.toString(), "appointmentId", appointmentId.toString()),
					SourceEventId.of(kind, appointmentId, occurredAt))));
	}

	private void post(UUID listingId, UUID buyerId, UUID sellerId, String kind, String text, UUID transactionId,
			Instant occurredAt, Map<String, ?> facts) {
		Map<String, Object> all = new HashMap<>(facts);
		all.put("transactionId", transactionId.toString());
		poster.post(new SystemMessage(listingId, buyerId, sellerId, kind, text, all,
				SourceEventId.of(kind, transactionId, occurredAt)));
	}

}

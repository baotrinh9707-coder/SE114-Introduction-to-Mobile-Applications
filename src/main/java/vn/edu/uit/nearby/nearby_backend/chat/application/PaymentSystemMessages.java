package vn.edu.uit.nearby.nearby_backend.chat.application;

import static vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext.price;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.chat.application.SystemMessagePoster.SystemMessage;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.SourceEventId;
import vn.edu.uit.nearby.nearby_backend.payment.PaymentSucceeded;
import vn.edu.uit.nearby.nearby_backend.payment.RefundCompleted;
import vn.edu.uit.nearby.nearby_backend.payment.TransferConfirmed;

/**
 * FR-CH-08, the payment part of register row CH-W1: one system message in the (listing,
 * buyer) conversation when a Safe Payment is held, when the seller confirms a VietQR
 * transfer and when the buyer is refunded (plan P5). Each message is keyed by its event,
 * so a replay from the outbox posts nothing.
 */
@Component
class PaymentSystemMessages {

	private final SystemMessagePoster poster;

	private final TradeContext context;

	PaymentSystemMessages(SystemMessagePoster poster, TradeContext context) {
		this.poster = poster;
		this.context = context;
	}

	@ApplicationModuleListener
	void onPaymentSucceeded(PaymentSucceeded e) {
		post(e.transactionId(), "PAYMENT_HELD",
				"Đã thanh toán " + price(e.amount() + e.fee()) + " (đang giữ hộ). Người bán có thể giao hàng.",
				e.paymentId(), e.occurredAt(), Map.of("amount", e.amount(), "fee", e.fee()));
	}

	@ApplicationModuleListener
	void onTransferConfirmed(TransferConfirmed e) {
		post(e.transactionId(), "TRANSFER_CONFIRMED",
				"Người bán xác nhận đã nhận tiền chuyển khoản " + price(e.amount()) + ".", e.paymentId(),
				e.occurredAt(), Map.of("amount", e.amount()));
	}

	@ApplicationModuleListener
	void onRefundCompleted(RefundCompleted e) {
		post(e.transactionId(), "PAYMENT_REFUNDED", "Đã hoàn tiền " + price(e.amount()) + " cho người mua.",
				e.paymentId(), e.occurredAt(), Map.of("amount", e.amount(), "reason", e.reason()));
	}

	private void post(UUID transactionId, String kind, String text, UUID paymentId, Instant occurredAt,
			Map<String, Object> facts) {
		context.transaction(transactionId).ifPresent(t -> {
			Map<String, Object> all = new HashMap<>(facts);
			all.put("transactionId", transactionId.toString());
			all.put("paymentId", paymentId.toString());
			poster.post(new SystemMessage(t.listingId(), t.buyerId(), t.sellerId(), kind, text, all,
					SourceEventId.of(kind, paymentId, occurredAt)));
		});
	}

}

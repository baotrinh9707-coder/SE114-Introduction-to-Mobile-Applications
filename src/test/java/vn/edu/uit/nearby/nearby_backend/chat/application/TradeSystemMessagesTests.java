package vn.edu.uit.nearby.nearby_backend.chat.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import vn.edu.uit.nearby.nearby_backend.chat.application.SystemMessagePoster.SystemMessage;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentProposed;
import vn.edu.uit.nearby.nearby_backend.transaction.HandoverConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowReported;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferRejected;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferWithdrawn;
import vn.edu.uit.nearby.nearby_backend.transaction.ReceiptConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionAccepted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

class TradeSystemMessagesTests {

	private static final Instant AT = Instant.parse("2026-11-24T03:00:00Z");

	private final UUID tx = UUID.randomUUID();

	private final UUID listing = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private final UUID appointment = UUID.randomUUID();

	private final SystemMessagePoster poster = mock(SystemMessagePoster.class);

	private final TradeContext context = mock(TradeContext.class);

	private final TradeSystemMessages messages = new TradeSystemMessages(poster, context);

	@BeforeEach
	void aTransaction() {
		when(context.transaction(tx)).thenReturn(Optional.of(new TransactionSnapshot(tx, listing, buyer, seller,
				"ACCEPTED", 500_000, 450_000, "CASH", "NONE", false, 1)));
	}

	@Test
	@DisplayName("FR-CH-08: each transition posts one message of its kind, keyed by its event")
	void everyTransition() {
		messages.onOfferRejected(new OfferRejected(tx, listing, buyer, seller, null, AT));
		messages.onOfferRejected(new OfferRejected(tx, listing, buyer, seller, "LISTING_TAKEN", AT));
		messages.onOfferRejected(new OfferRejected(tx, listing, buyer, seller, "SANCTION", AT));
		messages.onOfferWithdrawn(new OfferWithdrawn(tx, listing, buyer, seller, AT));
		messages.onOfferExpired(new OfferExpired(tx, listing, buyer, seller, AT));
		messages.onTransactionAccepted(new TransactionAccepted(tx, listing, buyer, seller, "RESERVATION", 1, AT));
		messages.onTransactionAccepted(new TransactionAccepted(tx, listing, buyer, seller, "MARK_SOLD", 1, AT));
		messages.onHandoverConfirmed(new HandoverConfirmed(tx, listing, buyer, seller, false, AT));
		messages.onReceiptConfirmed(new ReceiptConfirmed(tx, listing, buyer, seller, false, AT));
		messages.onReceiptConfirmed(new ReceiptConfirmed(tx, listing, buyer, seller, true, AT));
		messages.onTransactionCompleted(new TransactionCompleted(tx, listing, buyer, seller, 1, true, AT));
		messages.onTransactionCancelled(
				new TransactionCancelled(tx, listing, buyer, seller, "CHANGED_MIND", buyer, null, true, AT));
		messages.onTransactionCancelled(
				new TransactionCancelled(tx, listing, buyer, seller, "OTHER", null, "SANCTION", false, AT));
		messages.onTransactionCancelled(
				new TransactionCancelled(tx, listing, buyer, seller, "BUYER_DENIED", buyer, null, false, AT));
		messages.onTransactionExpired(new TransactionExpired(tx, listing, buyer, seller, AT));
		messages.onAppointmentProposed(new AppointmentProposed(appointment, tx, buyer, seller, AT, "Cafe", AT));
		messages.onAppointmentConfirmed(new AppointmentConfirmed(appointment, tx, seller, buyer, AT, "Cafe", AT));
		messages.onAppointmentCancelled(new AppointmentCancelled(appointment, tx, buyer, seller, seller, AT, AT));
		messages.onAppointmentCancelled(new AppointmentCancelled(appointment, tx, buyer, seller, null, AT, AT));
		messages.onNoShowReported(new NoShowReported(appointment, tx, buyer, seller, AT, AT));
		messages.onNoShowConfirmed(new NoShowConfirmed(appointment, tx, buyer, seller, AT));

		ArgumentCaptor<SystemMessage> posted = ArgumentCaptor.forClass(SystemMessage.class);
		verify(poster, org.mockito.Mockito.times(17)).post(posted.capture());
		List<SystemMessage> all = posted.getAllValues();
		assertThat(all).extracting(SystemMessage::kind)
			.containsExactly("OFFER_REJECTED", "OFFER_REJECTED", "OFFER_REJECTED", "OFFER_WITHDRAWN", "OFFER_EXPIRED",
					"TRANSACTION_ACCEPTED", "HANDOVER_CONFIRMED", "RECEIPT_CONFIRMED", "TRANSACTION_COMPLETED",
					"TRANSACTION_CANCELLED", "TRANSACTION_CANCELLED", "TRANSACTION_EXPIRED", "APPOINTMENT_PROPOSED",
					"APPOINTMENT_CONFIRMED", "APPOINTMENT_CANCELLED", "NO_SHOW_REPORTED", "NO_SHOW_CONFIRMED");
		assertThat(all.get(0).text()).isEqualTo("Người bán đã từ chối đề nghị.");
		assertThat(all.get(1).text()).contains("đã được giữ chỗ hoặc đã bán");
		assertThat(all.get(2).text()).contains("bị xử lý vi phạm");
		assertThat(all.get(9).text()).isEqualTo("Người mua đã huỷ giao dịch (đổi ý).");
		assertThat(all.get(10).text()).startsWith("Hệ thống đã huỷ giao dịch");
		assertThat(all).allSatisfy(message -> assertThat(message.listingId()).isEqualTo(listing));
	}

	@Test
	@DisplayName("an appointment of an unknown transaction posts nothing")
	void unknownTransaction() {
		UUID unknown = UUID.randomUUID();
		when(context.transaction(unknown)).thenReturn(Optional.empty());

		messages.onAppointmentProposed(new AppointmentProposed(appointment, unknown, buyer, seller, AT, "Cafe", AT));

		verify(poster, org.mockito.Mockito.never()).post(any());
	}

	@Test
	void pricesAndTimesAreVietnamese() {
		assertThat(TradeContext.price(450_000)).isEqualTo("450.000 ₫");
		assertThat(TradeContext.time(AT)).isEqualTo("10:00 24/11/2026");
	}

}

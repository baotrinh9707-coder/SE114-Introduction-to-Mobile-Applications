package vn.edu.uit.nearby.nearby_backend.chat.notification.application;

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
import org.mockito.Mockito;

import vn.edu.uit.nearby.nearby_backend.chat.application.TradeContext;
import vn.edu.uit.nearby.nearby_backend.chat.notification.application.NotificationService.Request;
import vn.edu.uit.nearby.nearby_backend.chat.notification.domain.NotificationType;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentProposed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentReminderDue;
import vn.edu.uit.nearby.nearby_backend.transaction.HandoverConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowReported;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferRejected;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferWithdrawn;
import vn.edu.uit.nearby.nearby_backend.transaction.ReceiptConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionAccepted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionSnapshot;

class TradeNotificationsTests {

	private static final Instant AT = Instant.parse("2026-11-24T03:00:00Z");

	private final UUID tx = UUID.randomUUID();

	private final UUID listing = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	private final UUID seller = UUID.randomUUID();

	private final UUID appointment = UUID.randomUUID();

	private final NotificationService service = mock(NotificationService.class);

	private final TradeContext context = mock(TradeContext.class);

	private final TradeNotifications notifications = new TradeNotifications(service, context);

	@BeforeEach
	void aTransaction() {
		when(context.transaction(tx)).thenReturn(Optional.of(new TransactionSnapshot(tx, listing, buyer, seller,
				"ACCEPTED", 500_000, 450_000, "CASH", "NONE", false, 1)));
		when(context.listingTitle(any())).thenReturn("Xe đạp");
		when(context.name(any())).thenReturn("An");
	}

	@Test
	@DisplayName("FR-NT-01: each trade event reaches the right party with the A22 deep link")
	void recipients() {
		notifications.onTransactionAccepted(new TransactionAccepted(tx, listing, buyer, seller, "OFFER", 1, AT));
		notifications.onTransactionAccepted(new TransactionAccepted(tx, listing, buyer, seller, "RESERVATION", 1, AT));
		notifications.onTransactionAccepted(new TransactionAccepted(tx, listing, buyer, seller, "MARK_SOLD", 1, AT));
		notifications.onOfferRejected(new OfferRejected(tx, listing, buyer, seller, null, AT));
		notifications.onOfferWithdrawn(new OfferWithdrawn(tx, listing, buyer, seller, AT));
		notifications.onOfferExpired(new OfferExpired(tx, listing, buyer, seller, AT));
		notifications.onHandoverConfirmed(new HandoverConfirmed(tx, listing, buyer, seller, false, AT));
		notifications.onHandoverConfirmed(new HandoverConfirmed(tx, listing, buyer, seller, true, AT));
		notifications.onReceiptConfirmed(new ReceiptConfirmed(tx, listing, buyer, seller, false, AT));
		notifications.onTransactionCancelled(
				new TransactionCancelled(tx, listing, buyer, seller, "CHANGED_MIND", seller, null, false, AT));
		notifications.onTransactionCancelled(
				new TransactionCancelled(tx, listing, buyer, seller, "OTHER", null, "SANCTION", false, AT));
		notifications.onTransactionCancelled(
				new TransactionCancelled(tx, listing, buyer, seller, "BUYER_DENIED", buyer, null, false, AT));
		notifications.onTransactionExpired(new TransactionExpired(tx, listing, buyer, seller, AT));
		notifications.onAppointmentProposed(new AppointmentProposed(appointment, tx, buyer, seller, AT, "Cafe", AT));
		notifications.onAppointmentConfirmed(new AppointmentConfirmed(appointment, tx, seller, buyer, AT, "Cafe", AT));
		notifications.onAppointmentCancelled(new AppointmentCancelled(appointment, tx, buyer, seller, buyer, AT, AT));
		notifications.onAppointmentCancelled(new AppointmentCancelled(appointment, tx, buyer, seller, null, AT, AT));
		notifications
			.onAppointmentReminderDue(new AppointmentReminderDue(appointment, tx, buyer, seller, AT, "Cafe", AT));
		notifications.onNoShowReported(new NoShowReported(appointment, tx, buyer, seller, AT, AT));

		ArgumentCaptor<Request> sent = ArgumentCaptor.forClass(Request.class);
		verify(service, Mockito.atLeastOnce()).notify(sent.capture());
		List<String> got = sent.getAllValues()
			.stream()
			.map(r -> r.type() + "->" + (r.recipientId().equals(buyer) ? "buyer" : "seller"))
			.toList();
		assertThat(got).containsExactly("OFFER_ACCEPTED->buyer", "RESERVATION_CREATED->buyer", "OFFER_REJECTED->buyer",
				"OFFER_WITHDRAWN->seller", "OFFER_EXPIRED->buyer", "OFFER_EXPIRED->seller", "HANDOVER_CONFIRMED->buyer",
				"RECEIPT_CONFIRMED->seller", "TRANSACTION_CANCELLED->buyer", "TRANSACTION_CANCELLED->buyer",
				"TRANSACTION_CANCELLED->seller", "TRANSACTION_EXPIRED->buyer", "TRANSACTION_EXPIRED->seller",
				"APPOINTMENT_PROPOSED->seller", "APPOINTMENT_CONFIRMED->buyer", "APPOINTMENT_CANCELLED->seller",
				"APPOINTMENT_REMINDER->buyer", "APPOINTMENT_REMINDER->seller", "NO_SHOW_REPORTED->seller");
		assertThat(sent.getAllValues()).allSatisfy(r -> assertThat(r.targetId()).isEqualTo(tx.toString()));
	}

	@Test
	@DisplayName("every new trade type renders with the arguments its listener gives")
	void templatesRender() {
		assertThat(NotificationType.NO_SHOW_REPORTED
			.render(tx.toString(),
					java.util.Map.of("partner", "An", "deadline", "10:00 26/11/2026", "listing", "Xe đạp"))
			.body()).contains("10:00 26/11/2026");
		assertThat(NotificationType.APPOINTMENT_PROPOSED
			.render(tx.toString(),
					java.util.Map.of("partner", "An", "time", "10:00", "place", "Cafe", "listing", "Xe đạp"))
			.title()).isNotBlank();
	}

}

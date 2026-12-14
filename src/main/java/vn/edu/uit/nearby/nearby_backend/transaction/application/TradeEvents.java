package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Instant;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentCancelled;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentProposed;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentReminderDue;
import vn.edu.uit.nearby.nearby_backend.transaction.HandoverConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.LateCancellationRecorded;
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
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeTimings;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;

/**
 * Builds the trade events (SRS appendix B) from the changed aggregates and publishes them
 * into the outbox of the current database transaction.
 */
@Component
class TradeEvents {

	private final ApplicationEventPublisher publisher;

	TradeEvents(ApplicationEventPublisher publisher) {
		this.publisher = publisher;
	}

	void offerCreated(Transaction t) {
		publisher.publishEvent(new OfferCreated(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getCurrentPrice(), t.getExpiresAt(), t.getCreatedAt()));
	}

	void offerRejected(Transaction t, @Nullable String cause) {
		publisher.publishEvent(new OfferRejected(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(), cause,
				t.getUpdatedAt()));
	}

	void offerWithdrawn(Transaction t) {
		publisher.publishEvent(
				new OfferWithdrawn(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(), t.getUpdatedAt()));
	}

	void offerExpired(Transaction t) {
		publisher.publishEvent(
				new OfferExpired(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(), t.getUpdatedAt()));
	}

	void accepted(Transaction t) {
		publisher.publishEvent(new TransactionAccepted(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getOrigin().name(), t.getCurrentPrice(), t.getUpdatedAt()));
	}

	void saleMarked(Transaction t, TradeTimings timings) {
		Instant markedAt = t.getSaleMarkedAt() == null ? t.getUpdatedAt() : t.getSaleMarkedAt();
		publisher.publishEvent(new SaleMarked(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getCurrentPrice(), markedAt.plus(timings.saleDenyWindow()), markedAt));
	}

	void saleDenied(Transaction t) {
		publisher.publishEvent(
				new SaleDenied(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(), t.getUpdatedAt()));
	}

	void handoverConfirmed(Transaction t) {
		publisher.publishEvent(new HandoverConfirmed(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getStatus() == TransactionStatus.COMPLETED, t.getUpdatedAt()));
	}

	void receiptConfirmed(Transaction t) {
		publisher.publishEvent(new ReceiptConfirmed(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getStatus() == TransactionStatus.COMPLETED, t.getUpdatedAt()));
	}

	void completed(Transaction t) {
		publisher.publishEvent(new TransactionCompleted(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getCurrentPrice(), t.isAutoConfirmed(), t.getUpdatedAt()));
	}

	void cancelled(Transaction t) {
		String cause = t.getCancelledBy() == null ? t.getCancelNote() : null;
		publisher.publishEvent(new TransactionCancelled(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(),
				t.getCancelReason().name(), t.getCancelledBy(), cause, t.isLateCancellation(), t.getUpdatedAt()));
		UUID canceller = t.getCancelledBy();
		if (t.isLateCancellation() && canceller != null) {
			publisher.publishEvent(
					new LateCancellationRecorded(t.getId(), canceller, t.counterpartOf(canceller), t.getUpdatedAt()));
		}
	}

	void expired(Transaction t) {
		publisher.publishEvent(
				new TransactionExpired(t.getId(), t.getListingId(), t.getBuyerId(), t.getSellerId(), t.getUpdatedAt()));
	}

	void appointmentProposed(Appointment a, UUID counterpartId) {
		publisher.publishEvent(new AppointmentProposed(a.getId(), a.getTransactionId(), a.getProposedBy(),
				counterpartId, a.getMeetAt(), a.getPlaceName(), a.getUpdatedAt()));
	}

	void appointmentConfirmed(Appointment a, UUID confirmedBy, UUID counterpartId) {
		publisher.publishEvent(new AppointmentConfirmed(a.getId(), a.getTransactionId(), confirmedBy, counterpartId,
				a.getMeetAt(), a.getPlaceName(), a.getUpdatedAt()));
	}

	void appointmentCancelled(Appointment a, Transaction t, @Nullable UUID cancelledBy) {
		publisher.publishEvent(new AppointmentCancelled(a.getId(), a.getTransactionId(), t.getBuyerId(),
				t.getSellerId(), cancelledBy, a.getMeetAt(), a.getUpdatedAt()));
	}

	void appointmentReminderDue(Appointment a, Transaction t) {
		publisher.publishEvent(new AppointmentReminderDue(a.getId(), a.getTransactionId(), t.getBuyerId(),
				t.getSellerId(), a.getMeetAt(), a.getPlaceName(), a.getUpdatedAt()));
	}

	void noShowReported(Appointment a) {
		publisher.publishEvent(new NoShowReported(a.getId(), a.getTransactionId(), a.getNoShowReportedBy(),
				a.getNoShowReportedUserId(), a.getContestDeadlineAt(), a.getUpdatedAt()));
	}

	void noShowConfirmed(Appointment a) {
		publisher.publishEvent(new NoShowConfirmed(a.getId(), a.getTransactionId(), a.getNoShowReportedBy(),
				a.getNoShowReportedUserId(), a.getUpdatedAt()));
	}

}

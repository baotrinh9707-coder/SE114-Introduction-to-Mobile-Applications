package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.transaction.DisputeSettlement;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionHold;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Actor;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.AppointmentRepository;

/**
 * Moderation's hold on transactions (registers TX-W1..TX-W3, MD-W2).
 */
@Service
@Transactional
class TransactionHoldService implements TransactionHold {

	private final TransactionTransitions transitions;

	private final AppointmentService appointmentService;

	private final AppointmentRepository appointments;

	private final TransactionEffects effects;

	private final TradeEvents events;

	TransactionHoldService(TransactionTransitions transitions, AppointmentService appointmentService,
			AppointmentRepository appointments, TransactionEffects effects, TradeEvents events) {
		this.transitions = transitions;
		this.appointmentService = appointmentService;
		this.appointments = appointments;
		this.effects = effects;
		this.events = events;
	}

	@Override
	public void hold(UUID transactionId, UUID moderatorOrReporterId, String reason) {
		Transaction transaction = transitions.lock(transactionId);
		if (transaction.isOnHold()) {
			return;
		}
		transitions.record(transaction, transaction.hold(Actor.user(moderatorOrReporterId), reason, transitions.now()),
				null);
	}

	@Override
	public void resume(UUID transactionId, UUID userId, String reason) {
		Transaction transaction = transitions.lock(transactionId);
		transaction.resume(Actor.user(userId), reason, transitions.now())
			.ifPresent(entry -> transitions.record(transaction, entry, null));
	}

	@Override
	public void settle(UUID transactionId, DisputeSettlement settlement, UUID moderatorId, String reason) {
		Transaction transaction = transitions.lock(transactionId);
		if (settlement != DisputeSettlement.RESUME && transaction.getStatus() != TransactionStatus.ACCEPTED) {
			return;
		}
		Instant now = transitions.now();
		transaction.settleDispute(settlement, moderatorId, reason, now).ifPresent(entry -> {
			transitions.record(transaction, entry, null);
			switch (settlement) {
				case CANCEL -> effects.ended(transaction, now);
				case COMPLETE -> effects.completed(transaction, now);
				case RESUME -> {
				}
			}
		});
	}

	@Override
	public NoShowContest contestNoShow(UUID appointmentId, UUID userId) {
		Appointment appointment = appointmentService.contestNoShow(userId, appointmentId);
		return new NoShowContest(appointment.getId(), appointment.getTransactionId(),
				Objects.requireNonNull(appointment.getNoShowReportedBy()),
				Objects.requireNonNull(appointment.getContestDeadlineAt()));
	}

	@Override
	public void settleNoShow(UUID appointmentId, boolean noShowConfirmed) {
		Appointment appointment = appointments.findLockedById(appointmentId)
			.orElseThrow(
					() -> new ResourceNotFoundException(ErrorCodes.APPOINTMENT_NOT_FOUND, "Appointment not found."));
		if (appointment.settleContest(noShowConfirmed, transitions.now())) {
			events.noShowConfirmed(appointment);
		}
	}

}

package vn.edu.uit.nearby.nearby_backend.transaction.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.uit.nearby.nearby_backend.identity.LocationConsents;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Actor;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment.MeetingPlan;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.AppointmentStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionStatus;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.AppointmentCheckInStore;
import vn.edu.uit.nearby.nearby_backend.transaction.infrastructure.AppointmentRepository;

/**
 * UC-TX-06 appointments (FR-TX-07) and UC-TX-10 no-show (FR-TX-11). The transaction is
 * always locked before the appointment, so commands on one trade run one after the other.
 */
@Service
@Transactional
public class AppointmentService {

	private static final String NO_SHOW_CONTESTED = "NO_SHOW_CONTESTED";

	private static final Duration CHECK_IN_LEAD = Duration.ofMinutes(30);

	private static final Duration NONCE_TTL = Duration.ofMinutes(2);

	private static final Duration MAX_FIX_AGE = Duration.ofMinutes(1);

	private static final Duration MAX_CLOCK_SKEW = Duration.ofSeconds(5);

	private static final int CHECK_IN_RADIUS_METERS = 100;

	private final AppointmentRepository appointments;

	private final TransactionTransitions transitions;

	private final TradeEvents events;

	private final AppointmentCheckInStore checkIns;

	private final LocationConsents locationConsents;

	AppointmentService(AppointmentRepository appointments, TransactionTransitions transitions, TradeEvents events,
			AppointmentCheckInStore checkIns, LocationConsents locationConsents) {
		this.appointments = appointments;
		this.transitions = transitions;
		this.events = events;
		this.checkIns = checkIns;
		this.locationConsents = locationConsents;
	}

	/**
	 * A party proposes a meeting for an ACCEPTED transaction. A live one (PROPOSED or
	 * CONFIRMED) is superseded by the new proposal (reschedule, C-15).
	 */
	public Appointment propose(UUID userId, UUID transactionId, MeetingPlan plan) {
		Transaction transaction = transitions.lockForParty(transactionId, userId, null);
		requireAccepted(transaction);
		Instant now = transitions.now();
		Optional<Appointment> live = appointments.findLive(transactionId);
		Appointment proposal;
		if (live.isPresent()) {
			Appointment current = live.get();
			proposal = current.reschedule(userId, plan, now);
			appointments.saveAndFlush(current);
		}
		else {
			proposal = Appointment.propose(transactionId, userId, plan, now);
		}
		Appointment saved = appointments.saveAndFlush(proposal);
		events.appointmentProposed(saved, transaction.counterpartOf(userId));
		return saved;
	}

	/**
	 * A party replaces a PROPOSED or CONFIRMED appointment with a new time and place
	 * (FR-TX-07, C-15); the old one is SUPERSEDED.
	 */
	public Appointment reschedule(UUID userId, UUID appointmentId, MeetingPlan plan) {
		Locked locked = lock(userId, appointmentId);
		requireAccepted(locked.transaction());
		Appointment replacement = locked.appointment().reschedule(userId, plan, transitions.now());
		appointments.saveAndFlush(locked.appointment());
		Appointment saved = appointments.saveAndFlush(replacement);
		events.appointmentProposed(saved, locked.transaction().counterpartOf(userId));
		return saved;
	}

	public Appointment confirm(UUID userId, UUID appointmentId) {
		Locked locked = lock(userId, appointmentId);
		requireAccepted(locked.transaction());
		locked.appointment().confirm(userId, transitions.now());
		events.appointmentConfirmed(locked.appointment(), userId, locked.transaction().counterpartOf(userId));
		return locked.appointment();
	}

	public Appointment decline(UUID userId, UUID appointmentId) {
		Locked locked = lock(userId, appointmentId);
		locked.appointment().decline(userId, transitions.now());
		return locked.appointment();
	}

	public Appointment cancel(UUID userId, UUID appointmentId) {
		Locked locked = lock(userId, appointmentId);
		if (locked.appointment().cancel(userId, transitions.now())) {
			events.appointmentCancelled(locked.appointment(), locked.transaction(), userId);
		}
		return locked.appointment();
	}

	/**
	 * UC-TX-10: a party reports the other absent from
	 * {@code appointment.noshow_grace_minutes} after a CONFIRMED meeting.
	 */
	public Appointment reportNoShow(UUID userId, UUID appointmentId) {
		Locked locked = lock(userId, appointmentId);
		Transaction transaction = locked.transaction();
		locked.appointment()
			.reportNoShow(userId, transaction.counterpartOf(userId), transitions.now(), transitions.timings());
		events.noShowReported(locked.appointment());
		return locked.appointment();
	}

	/**
	 * The reported party contests: the appointment is DISPUTED and the transaction is
	 * held until Moderation decides (TX-W3).
	 */
	Appointment contestNoShow(UUID userId, UUID appointmentId) {
		Locked locked = lock(userId, appointmentId);
		Instant now = transitions.now();
		locked.appointment().contestNoShow(userId, now);
		Transaction transaction = locked.transaction();
		if (transaction.getStatus() == TransactionStatus.ACCEPTED && !transaction.isOnHold()) {
			transitions.record(transaction, transaction.hold(Actor.user(userId), NO_SHOW_CONTESTED, now), null);
		}
		return locked.appointment();
	}

	public CheckInNonce issueCheckInNonce(UUID userId, UUID appointmentId) {
		Locked locked = lock(userId, appointmentId);
		Instant now = transitions.now();
		Instant closesAt = requireCheckIn(locked, userId, now).closesAt();
		Instant expiresAt = now.plus(NONCE_TTL);
		if (expiresAt.isAfter(closesAt)) {
			expiresAt = closesAt;
		}
		UUID nonce = UUID.randomUUID();
		checkIns.issueNonce(appointmentId, userId, nonce, expiresAt);
		return new CheckInNonce(nonce, expiresAt);
	}

	public CheckInReceipt checkIn(UUID userId, UUID appointmentId, UUID nonce, GeoPoint point, double accuracyMeters,
			Instant fixTime) {
		Locked locked = lock(userId, appointmentId);
		Instant now = transitions.now();
		CheckInWindow window = requireCheckIn(locked, userId, now);
		if (!checkIns.consumeNonce(appointmentId, userId, nonce, now)) {
			throw new ConflictException(ErrorCodes.CHECK_IN_NONCE_INVALID, "Request a fresh check-in nonce.");
		}
		if (!window.contains(fixTime) || fixTime.isBefore(now.minus(MAX_FIX_AGE))
				|| fixTime.isAfter(now.plus(MAX_CLOCK_SKEW))) {
			throw staleFix();
		}
		if (!checkIns.saveFix(appointmentId, userId, point, accuracyMeters, fixTime, now)) {
			throw staleFix();
		}
		return new CheckInReceipt(appointmentId, now);
	}

	public CheckInProgress checkInProgress(UUID userId, UUID appointmentId) {
		Locked locked = lock(userId, appointmentId);
		requireConfirmedMeeting(locked);
		Appointment meeting = locked.appointment();
		if (meeting.placePoint() == null) {
			return new CheckInProgress(appointmentId, CheckInStatus.NO_MEETING_POINT);
		}
		CheckInWindow window = checkInWindow(meeting);
		CheckInStatus status = checkIns
			.areBothNearMeeting(appointmentId, userId, locked.transaction().counterpartOf(userId), window.opensAt(),
					window.closesAt(), CHECK_IN_RADIUS_METERS)
			.map(near -> near ? CheckInStatus.BOTH_NEAR_MEETING : CheckInStatus.OUTSIDE_RANGE)
			.orElse(CheckInStatus.WAITING);
		return new CheckInProgress(appointmentId, status);
	}

	private CheckInWindow requireCheckIn(Locked locked, UUID userId, Instant now) {
		requireConfirmedMeeting(locked);
		CheckInWindow window = checkInWindow(locked.appointment());
		if (!window.contains(now)) {
			throw new ConflictException(ErrorCodes.CHECK_IN_WINDOW_CLOSED, "Check-in is outside the meeting window.",
					Map.of("opensAt", window.opensAt(), "closesAt", window.closesAt()));
		}
		locationConsents.requireConsent(userId);
		return window;
	}

	private static void requireConfirmedMeeting(Locked locked) {
		requireAccepted(locked.transaction());
		if (locked.appointment().getStatus() != AppointmentStatus.CONFIRMED || locked.transaction().isOnHold()) {
			throw new ConflictException(ErrorCodes.INVALID_APPOINTMENT_STATE,
					"Check-in requires a confirmed meeting and a transaction that is not on hold.");
		}
	}

	private CheckInWindow checkInWindow(Appointment meeting) {
		Instant meetAt = meeting.getMeetAt();
		return new CheckInWindow(meetAt.minus(CHECK_IN_LEAD), meetAt.plus(transitions.timings().noShowGrace()));
	}

	private static UnprocessableRequestException staleFix() {
		return new UnprocessableRequestException(ErrorCodes.CHECK_IN_FIX_STALE,
				"Capture a new GPS fix in the check-in window.");
	}

	private Locked lock(UUID userId, UUID appointmentId) {
		UUID transactionId = appointments.findTransactionIdByAppointmentId(appointmentId)
			.orElseThrow(AppointmentService::notFound);
		Transaction transaction;
		try {
			transaction = transitions.lockForParty(transactionId, userId, null);
		}
		catch (ResourceNotFoundException ex) {
			throw notFound();
		}
		Appointment appointment = appointments.findLockedById(appointmentId).orElseThrow(AppointmentService::notFound);
		return new Locked(transaction, appointment);
	}

	private static void requireAccepted(Transaction transaction) {
		if (transaction.getStatus() != TransactionStatus.ACCEPTED) {
			throw new ConflictException(ErrorCodes.TRANSACTION_NOT_ACCEPTED,
					"Meetings are arranged for an accepted transaction.");
		}
	}

	private static ResourceNotFoundException notFound() {
		return new ResourceNotFoundException(ErrorCodes.APPOINTMENT_NOT_FOUND, "Appointment not found.");
	}

	private record Locked(Transaction transaction, Appointment appointment) {

	}

	private record CheckInWindow(Instant opensAt, Instant closesAt) {

		boolean contains(Instant time) {
			return !time.isBefore(opensAt) && time.isBefore(closesAt);
		}

	}

	public record CheckInNonce(UUID nonce, Instant expiresAt) {

	}

	public record CheckInReceipt(UUID appointmentId, Instant recordedAt) {

	}

	public record CheckInProgress(UUID appointmentId, CheckInStatus status) {

	}

	public enum CheckInStatus {

		WAITING, OUTSIDE_RANGE, BOTH_NEAR_MEETING, NO_MEETING_POINT

	}

}

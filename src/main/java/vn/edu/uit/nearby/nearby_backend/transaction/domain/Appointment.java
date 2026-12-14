package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.jspecify.annotations.Nullable;
import org.locationtech.jts.geom.Point;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;

/**
 * A meeting of the two parties of an ACCEPTED transaction (FR-TX-07, {@code tab:sm-appt})
 * and its no-show report (FR-TX-11). The application checks that the actor is a party of
 * the transaction; this class checks which party may act and when.
 */
@Getter
@Entity
@Table(name = "appointments")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Appointment {

	@Id
	private UUID id;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private UUID transactionId;

	@Column(name = "proposed_by", nullable = false, updatable = false)
	private UUID proposedBy;

	@Column(name = "meet_at", nullable = false, updatable = false)
	private Instant meetAt;

	@Column(name = "place_name", nullable = false, updatable = false)
	private String placeName;

	@Getter(AccessLevel.NONE)
	@Column(name = "place_location", columnDefinition = "geography(Point,4326)", updatable = false)
	private @Nullable Point placeLocation;

	private @Nullable String note;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private AppointmentStatus status;

	@Column(name = "superseded_by")
	private @Nullable UUID supersededBy;

	@Column(name = "responded_at")
	private @Nullable Instant respondedAt;

	@Column(name = "cancelled_by")
	private @Nullable UUID cancelledBy;

	@Column(name = "cancelled_at")
	private @Nullable Instant cancelledAt;

	@Column(name = "reminder_sent_at")
	private @Nullable Instant reminderSentAt;

	@Column(name = "noshow_reported_by")
	private @Nullable UUID noShowReportedBy;

	@Column(name = "noshow_reported_user_id")
	private @Nullable UUID noShowReportedUserId;

	@Column(name = "noshow_reported_at")
	private @Nullable Instant noShowReportedAt;

	@Column(name = "contest_deadline_at")
	private @Nullable Instant contestDeadlineAt;

	@Column(name = "contested_at")
	private @Nullable Instant contestedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private long version;

	private Appointment(UUID transactionId, UUID proposedBy, MeetingPlan plan, Instant now) {
		this.id = UUID.randomUUID();
		this.transactionId = transactionId;
		this.proposedBy = proposedBy;
		this.meetAt = truncated(plan.meetAt());
		this.placeName = plan.placeName();
		GeoPoint location = plan.location();
		this.placeLocation = location == null ? null : location.toPoint();
		this.note = plan.note();
		this.status = AppointmentStatus.PROPOSED;
		this.createdAt = truncated(now);
		this.updatedAt = this.createdAt;
	}

	/**
	 * A party proposes a time and place; the time must be in the future. The caller
	 * checks that the transaction is ACCEPTED and that no live appointment exists.
	 */
	public static Appointment propose(UUID transactionId, UUID proposedBy, MeetingPlan plan, Instant now) {
		requireFuture(plan, now);
		return new Appointment(transactionId, proposedBy, plan, now);
	}

	public @Nullable GeoPoint placePoint() {
		Point point = placeLocation;
		return point == null ? null : GeoPoint.from(point);
	}

	/**
	 * The other party accepts the proposal.
	 */
	public void confirm(UUID userId, Instant now) {
		requireCounterpartOfProposer(userId);
		requireStatus(AppointmentStatus.PROPOSED, "confirmed");
		status = AppointmentStatus.CONFIRMED;
		respondedAt = truncated(now);
		touch(now);
	}

	/**
	 * The other party declines the proposal.
	 */
	public void decline(UUID userId, Instant now) {
		requireCounterpartOfProposer(userId);
		requireStatus(AppointmentStatus.PROPOSED, "declined");
		status = AppointmentStatus.DECLINED;
		respondedAt = truncated(now);
		touch(now);
	}

	/**
	 * A party proposes another time and place: this appointment is SUPERSEDED by the
	 * returned one. A PROPOSED or a CONFIRMED appointment is rescheduled
	 * ({@code tab:sm-appt}, C-15: CONFIRMED -> SUPERSEDED is allowed).
	 */
	public Appointment reschedule(UUID userId, MeetingPlan plan, Instant now) {
		if (status != AppointmentStatus.PROPOSED && status != AppointmentStatus.CONFIRMED) {
			throw invalidState("rescheduled");
		}
		requireFuture(plan, now);
		Appointment replacement = new Appointment(transactionId, userId, plan, now);
		status = AppointmentStatus.SUPERSEDED;
		supersededBy = replacement.id;
		touch(now);
		return replacement;
	}

	/**
	 * A party cancels a live appointment.
	 * @return whether it had been CONFIRMED, which is when {@code AppointmentCancelled}
	 * is published
	 */
	public boolean cancel(UUID userId, Instant now) {
		if (!status.isLive()) {
			throw invalidState("cancelled");
		}
		boolean wasConfirmed = status == AppointmentStatus.CONFIRMED;
		status = AppointmentStatus.CANCELLED;
		cancelledBy = userId;
		cancelledAt = truncated(now);
		touch(now);
		return wasConfirmed;
	}

	/**
	 * The transaction ended. COMPLETED turns a CONFIRMED appointment into DONE; any other
	 * end, or a PROPOSED appointment, cancels it. An appointment that is not live stays
	 * as it is.
	 * @return the status before, or {@code null} when nothing changed
	 */
	public @Nullable AppointmentStatus closeWithTransaction(boolean transactionCompleted, Instant now) {
		AppointmentStatus before = status;
		if (!before.isLive()) {
			return null;
		}
		if (transactionCompleted && before == AppointmentStatus.CONFIRMED) {
			status = AppointmentStatus.DONE;
		}
		else {
			status = AppointmentStatus.CANCELLED;
			cancelledAt = truncated(now);
		}
		touch(now);
		return before;
	}

	/**
	 * UC-SY-06: a CONFIRMED appointment within {@code appointment.reminder_minutes} of
	 * its time, not yet reminded, and not yet past.
	 */
	public boolean isReminderDue(Instant now, TradeTimings timings) {
		return status == AppointmentStatus.CONFIRMED && reminderSentAt == null && now.isBefore(meetAt)
				&& !now.isBefore(meetAt.minus(timings.reminderLead()));
	}

	/**
	 * Records the reminder once; a second call returns false.
	 */
	public boolean markReminderSent(Instant now, TradeTimings timings) {
		if (!isReminderDue(now, timings)) {
			return false;
		}
		reminderSentAt = truncated(now);
		touch(now);
		return true;
	}

	/**
	 * UC-TX-10: a party reports the other absent, at the earliest
	 * {@code appointment.noshow_grace_minutes} after the meeting time; the other party
	 * may contest within {@code trade.noshow_contest_hours}.
	 * @throws ConflictException {@code INVALID_APPOINTMENT_STATE} when the appointment is
	 * not CONFIRMED or the grace period has not passed (FR-TX-11 "409")
	 */
	public void reportNoShow(UUID reporterId, UUID absentUserId, Instant now, TradeTimings timings) {
		requireStatus(AppointmentStatus.CONFIRMED, "reported as a no-show");
		Instant earliest = meetAt.plus(timings.noShowGrace());
		if (now.isBefore(earliest)) {
			throw new ConflictException(
					ErrorCodes.INVALID_APPOINTMENT_STATE, "A no-show can be reported from "
							+ timings.noShowGrace().toMinutes() + " minutes after the meeting time.",
					Map.of("reportableFrom", earliest.toString()));
		}
		status = AppointmentStatus.NO_SHOW_REPORTED;
		noShowReportedBy = reporterId;
		noShowReportedUserId = absentUserId;
		noShowReportedAt = truncated(now);
		contestDeadlineAt = truncated(now.plus(timings.noShowContestWindow()));
		touch(now);
	}

	/**
	 * The reported party contests within the window; the appointment becomes DISPUTED and
	 * Moderation decides (TX-W3).
	 */
	public void contestNoShow(UUID userId, Instant now) {
		requireStatus(AppointmentStatus.NO_SHOW_REPORTED, "contested");
		if (!userId.equals(noShowReportedUserId)) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED,
					"Only the party reported absent can contest.");
		}
		Instant deadline = Objects.requireNonNull(contestDeadlineAt);
		if (now.isAfter(deadline)) {
			throw new ConflictException(ErrorCodes.INVALID_APPOINTMENT_STATE, "The contest window has closed.",
					Map.of("contestDeadlineAt", deadline.toString()));
		}
		status = AppointmentStatus.DISPUTED;
		contestedAt = truncated(now);
		touch(now);
	}

	/**
	 * No contest within the window: the no-show is confirmed ({@code NoShowConfirmed}). A
	 * second call, or a call before the deadline, returns false.
	 */
	public boolean confirmNoShowIfDue(Instant now) {
		Instant deadline = contestDeadlineAt;
		if (status != AppointmentStatus.NO_SHOW_REPORTED || deadline == null || now.isBefore(deadline)) {
			return false;
		}
		status = AppointmentStatus.NO_SHOW_CONFIRMED;
		touch(now);
		return true;
	}

	/**
	 * The NO_SHOW dispute about a contested report was decided or withdrawn (register
	 * MD-W2). {@code tab:sm-appt} has no row leaving DISPUTED (moderation plan R27): when
	 * the contest fails the no-show is confirmed as if nobody had contested; when it
	 * succeeds the appointment stays DISPUTED and nobody is penalised.
	 * @return whether the no-show is now confirmed
	 */
	public boolean settleContest(boolean noShowConfirmed, Instant now) {
		if (status != AppointmentStatus.DISPUTED || !noShowConfirmed) {
			return false;
		}
		status = AppointmentStatus.NO_SHOW_CONFIRMED;
		touch(now);
		return true;
	}

	private void requireCounterpartOfProposer(UUID userId) {
		if (proposedBy.equals(userId)) {
			throw new OperationNotAllowedException(ErrorCodes.ACCESS_DENIED, "The other party answers a proposal.");
		}
	}

	private void requireStatus(AppointmentStatus expected, String action) {
		if (status != expected) {
			throw invalidState(action);
		}
	}

	private ConflictException invalidState(String action) {
		return new ConflictException(ErrorCodes.INVALID_APPOINTMENT_STATE,
				"An appointment that is " + status + " cannot be " + action + ".", Map.of("status", status.name()));
	}

	private void touch(Instant now) {
		updatedAt = truncated(now);
	}

	private static void requireFuture(MeetingPlan plan, Instant now) {
		if (!plan.meetAt().isAfter(now)) {
			throw InvalidRequestException.invalidField("meetAt", "must be in the future");
		}
	}

	private static Instant truncated(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MILLIS);
	}

	/**
	 * Time, place name (1 to 100 characters), optional point and note (up to 200
	 * characters) of a meeting (field group TRX).
	 */
	public record MeetingPlan(Instant meetAt, String placeName, @Nullable GeoPoint location, @Nullable String note) {

		public static final int MAX_PLACE_NAME_LENGTH = 100;

		public static final int MAX_NOTE_LENGTH = 200;

		public MeetingPlan {
			Objects.requireNonNull(meetAt, "meetAt");
			if (placeName == null || placeName.isBlank()) {
				throw InvalidRequestException.invalidField("placeName", "must not be blank");
			}
			placeName = placeName.strip();
			if (placeName.length() > MAX_PLACE_NAME_LENGTH) {
				throw InvalidRequestException.invalidField("placeName", "must be at most 100 characters");
			}
			if (note != null) {
				note = note.isBlank() ? null : note.strip();
			}
			if (note != null && note.length() > MAX_NOTE_LENGTH) {
				throw InvalidRequestException.invalidField("note", "must be at most 200 characters");
			}
		}

	}

}

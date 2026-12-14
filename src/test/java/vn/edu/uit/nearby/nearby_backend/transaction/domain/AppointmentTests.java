package vn.edu.uit.nearby.nearby_backend.transaction.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.NOW;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionFixtures.TIMINGS;
import static vn.edu.uit.nearby.nearby_backend.transaction.domain.TransactionTests.assertCode;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import vn.edu.uit.nearby.nearby_backend.shared.error.ConflictException;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.OperationNotAllowedException;
import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment.MeetingPlan;

class AppointmentTests {

	private static final UUID TRANSACTION = UUID.randomUUID();

	private static final UUID BUYER = UUID.randomUUID();

	private static final UUID SELLER = UUID.randomUUID();

	private static final Instant MEET_AT = NOW.plus(Duration.ofDays(1));

	private static final GeoPoint PARK = new GeoPoint(10.7884, 106.6945);

	private static MeetingPlan plan(Instant at) {
		return new MeetingPlan(at, " Cổng chính Công viên Lê Văn Tám ", PARK, "Mang theo hộp");
	}

	private static Appointment proposed() {
		return Appointment.propose(TRANSACTION, BUYER, plan(MEET_AT), NOW);
	}

	private static Appointment confirmed() {
		Appointment appointment = proposed();
		appointment.confirm(SELLER, NOW);
		return appointment;
	}

	@Nested
	@DisplayName("propose (FR-TX-07)")
	class Propose {

		@Test
		void aProposalIsProposed() {
			Appointment appointment = proposed();

			assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.PROPOSED);
			assertThat(appointment.getPlaceName()).isEqualTo("Cổng chính Công viên Lê Văn Tám");
			assertThat(appointment.placePoint()).isEqualTo(PARK);
			assertThat(appointment.getNote()).isEqualTo("Mang theo hộp");
			assertThat(appointment.getProposedBy()).isEqualTo(BUYER);
		}

		@Test
		@DisplayName("TRX: the meeting time is in the future")
		void pastTimeRefused() {
			assertCode(() -> Appointment.propose(TRANSACTION, BUYER, plan(NOW), NOW), InvalidRequestException.class,
					"VALIDATION_FAILED");
		}

		@Test
		@DisplayName("place name 1..100 and note up to 200 characters; no point is allowed")
		void fields() {
			assertCode(() -> new MeetingPlan(MEET_AT, " ", null, null), InvalidRequestException.class,
					"VALIDATION_FAILED");
			assertCode(() -> new MeetingPlan(MEET_AT, "x".repeat(101), null, null), InvalidRequestException.class,
					"VALIDATION_FAILED");
			assertCode(() -> new MeetingPlan(MEET_AT, "Cafe", null, "x".repeat(201)), InvalidRequestException.class,
					"VALIDATION_FAILED");
			MeetingPlan plan = new MeetingPlan(MEET_AT, "x".repeat(100), null, "  ");
			assertThat(plan.note()).isNull();
			assertThat(Appointment.propose(TRANSACTION, BUYER, plan, NOW).placePoint()).isNull();
		}

	}

	@Nested
	@DisplayName("answer, reschedule, cancel (tab:sm-appt)")
	class Answer {

		@Test
		void theOtherPartyConfirms() {
			Appointment appointment = proposed();

			assertCode(() -> appointment.confirm(BUYER, NOW), OperationNotAllowedException.class, "ACCESS_DENIED");
			appointment.confirm(SELLER, NOW);

			assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.CONFIRMED);
			assertThat(appointment.getRespondedAt()).isEqualTo(NOW);
			assertCode(() -> appointment.confirm(SELLER, NOW), ConflictException.class, "INVALID_APPOINTMENT_STATE");
		}

		@Test
		void theOtherPartyDeclines() {
			Appointment appointment = proposed();

			assertCode(() -> appointment.decline(BUYER, NOW), OperationNotAllowedException.class, "ACCESS_DENIED");
			appointment.decline(SELLER, NOW);

			assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.DECLINED);
			assertThat(appointment.getStatus().isLive()).isFalse();
		}

		@Test
		@DisplayName("FR-TX-07: a reschedule supersedes the proposal with a new PROPOSED one")
		void reschedule() {
			Appointment appointment = proposed();

			Appointment replacement = appointment.reschedule(SELLER, plan(MEET_AT.plus(Duration.ofHours(2))), NOW);

			assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.SUPERSEDED);
			assertThat(appointment.getSupersededBy()).isEqualTo(replacement.getId());
			assertThat(replacement.getStatus()).isEqualTo(AppointmentStatus.PROPOSED);
			assertThat(replacement.getProposedBy()).isEqualTo(SELLER);
			assertThat(replacement.getTransactionId()).isEqualTo(TRANSACTION);
		}

		@Test
		@DisplayName("a PROPOSED or CONFIRMED appointment is rescheduled (C-15), to a future time")
		void rescheduleRules() {
			Appointment confirmedOne = confirmed();
			Appointment proposedOne = proposed();
			Appointment cancelledOne = proposed();
			cancelledOne.cancel(SELLER, NOW);

			Appointment replacement = confirmedOne.reschedule(SELLER, plan(MEET_AT.plus(Duration.ofHours(1))), NOW);
			assertThat(confirmedOne.getStatus()).isEqualTo(AppointmentStatus.SUPERSEDED);
			assertThat(confirmedOne.getSupersededBy()).isEqualTo(replacement.getId());
			assertThat(replacement.getStatus()).isEqualTo(AppointmentStatus.PROPOSED);
			assertCode(() -> cancelledOne.reschedule(SELLER, plan(MEET_AT), NOW), ConflictException.class,
					"INVALID_APPOINTMENT_STATE");
			assertCode(() -> proposedOne.reschedule(SELLER, plan(NOW.minusSeconds(1)), NOW),
					InvalidRequestException.class, "VALIDATION_FAILED");
		}

		@Test
		@DisplayName("cancelling tells whether it was CONFIRMED (AppointmentCancelled)")
		void cancel() {
			Appointment proposedOne = proposed();
			Appointment confirmedOne = confirmed();

			assertThat(proposedOne.cancel(BUYER, NOW)).isFalse();
			assertThat(confirmedOne.cancel(SELLER, NOW)).isTrue();
			assertThat(confirmedOne.getCancelledBy()).isEqualTo(SELLER);
			assertCode(() -> confirmedOne.cancel(SELLER, NOW), ConflictException.class, "INVALID_APPOINTMENT_STATE");
		}

		@Test
		@DisplayName("the end of the transaction: COMPLETED makes a CONFIRMED meeting DONE, anything else cancels")
		void closeWithTransaction() {
			Appointment done = confirmed();
			Appointment cancelledConfirmed = confirmed();
			Appointment cancelledProposal = proposed();
			Appointment declined = proposed();
			declined.decline(SELLER, NOW);

			assertThat(done.closeWithTransaction(true, NOW)).isEqualTo(AppointmentStatus.CONFIRMED);
			assertThat(done.getStatus()).isEqualTo(AppointmentStatus.DONE);
			assertThat(cancelledConfirmed.closeWithTransaction(false, NOW)).isEqualTo(AppointmentStatus.CONFIRMED);
			assertThat(cancelledConfirmed.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
			cancelledProposal.closeWithTransaction(true, NOW);
			assertThat(cancelledProposal.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
			assertThat(declined.closeWithTransaction(false, NOW)).isNull();
			assertThat(declined.getStatus()).isEqualTo(AppointmentStatus.DECLINED);
		}

	}

	@Nested
	@DisplayName("reminder (UC-SY-06)")
	class Reminder {

		@Test
		@DisplayName("due from 60 minutes before, once, only for CONFIRMED and not after the meeting")
		void reminderOnce() {
			Appointment appointment = confirmed();
			Instant sixtyBefore = MEET_AT.minus(Duration.ofMinutes(60));

			assertThat(appointment.isReminderDue(sixtyBefore.minusSeconds(1), TIMINGS)).isFalse();
			assertThat(appointment.markReminderSent(sixtyBefore, TIMINGS)).isTrue();
			assertThat(appointment.markReminderSent(sixtyBefore.plusSeconds(30), TIMINGS)).isFalse();
			assertThat(appointment.getReminderSentAt()).isEqualTo(sixtyBefore);
			assertThat(confirmed().isReminderDue(MEET_AT, TIMINGS)).isFalse();
			assertThat(proposed().isReminderDue(sixtyBefore, TIMINGS)).isFalse();
		}

	}

	@Nested
	@DisplayName("no-show (UC-TX-10, FR-TX-11)")
	class NoShow {

		@Test
		@DisplayName("29 minutes after the meeting is too early (409); 30 minutes opens a 48 h contest window")
		void report() {
			Appointment appointment = confirmed();

			assertCode(() -> appointment.reportNoShow(BUYER, SELLER, MEET_AT.plus(Duration.ofMinutes(29)), TIMINGS),
					ConflictException.class, "INVALID_APPOINTMENT_STATE");
			Instant at = MEET_AT.plus(Duration.ofMinutes(30));
			appointment.reportNoShow(BUYER, SELLER, at, TIMINGS);

			assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.NO_SHOW_REPORTED);
			assertThat(appointment.getNoShowReportedBy()).isEqualTo(BUYER);
			assertThat(appointment.getNoShowReportedUserId()).isEqualTo(SELLER);
			assertThat(appointment.getContestDeadlineAt()).isEqualTo(at.plus(Duration.ofHours(48)));
		}

		@Test
		@DisplayName("FR-TX-11: without a CONFIRMED appointment it is 409")
		void onlyConfirmed() {
			Appointment appointment = proposed();

			assertCode(() -> appointment.reportNoShow(BUYER, SELLER, MEET_AT.plus(Duration.ofHours(1)), TIMINGS),
					ConflictException.class, "INVALID_APPOINTMENT_STATE");
		}

		@Test
		@DisplayName("the reported party contests up to the deadline; the appointment is DISPUTED")
		void contest() {
			Appointment appointment = reported();
			Instant deadline = appointment.getContestDeadlineAt();

			assertCode(() -> appointment.contestNoShow(BUYER, deadline), OperationNotAllowedException.class,
					"ACCESS_DENIED");
			appointment.contestNoShow(SELLER, deadline);

			assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.DISPUTED);
			assertThat(appointment.getContestedAt()).isEqualTo(deadline);
			assertThat(appointment.confirmNoShowIfDue(deadline.plusSeconds(1))).isFalse();
		}

		@Test
		@DisplayName("after the deadline a contest is 409 and the job confirms the no-show once")
		void noContestConfirms() {
			Appointment appointment = reported();
			Instant deadline = appointment.getContestDeadlineAt();

			assertThat(appointment.confirmNoShowIfDue(deadline.minusSeconds(1))).isFalse();
			assertCode(() -> appointment.contestNoShow(SELLER, deadline.plusSeconds(1)), ConflictException.class,
					"INVALID_APPOINTMENT_STATE");
			assertThat(appointment.confirmNoShowIfDue(deadline)).isTrue();
			assertThat(appointment.getStatus()).isEqualTo(AppointmentStatus.NO_SHOW_CONFIRMED);
			assertThat(appointment.confirmNoShowIfDue(deadline.plusSeconds(10))).isFalse();
		}

		private Appointment reported() {
			Appointment appointment = confirmed();
			appointment.reportNoShow(BUYER, SELLER, MEET_AT.plus(Duration.ofHours(1)), TIMINGS);
			return appointment;
		}

	}

}

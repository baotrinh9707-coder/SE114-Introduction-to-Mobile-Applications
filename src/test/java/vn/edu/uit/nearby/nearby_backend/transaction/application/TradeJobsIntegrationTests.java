package vn.edu.uit.nearby.nearby_backend.transaction.application;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.edu.uit.nearby.nearby_backend.transaction.application.TransactionFlowIntegrationTests.assertCode;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import vn.edu.uit.nearby.nearby_backend.shared.geo.GeoPoint;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;
import vn.edu.uit.nearby.nearby_backend.transaction.AppointmentReminderDue;
import vn.edu.uit.nearby.nearby_backend.transaction.NoShowConfirmed;
import vn.edu.uit.nearby.nearby_backend.transaction.OfferExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionCompleted;
import vn.edu.uit.nearby.nearby_backend.transaction.TransactionExpired;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Appointment.MeetingPlan;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.TradeRole;
import vn.edu.uit.nearby.nearby_backend.transaction.domain.Transaction;

/**
 * UC-SY-02, UC-SY-03, UC-SY-06, the no-show confirmation and the appointment commands.
 * Each job is run twice: the second run changes nothing (FR-TX-12).
 */
@IntegrationTest
@RecordApplicationEvents
@Import(TransactionUpstreamFacades.class)
class TradeJobsIntegrationTests extends TradeTestSupport {

	@Autowired
	TradeJobs jobs;

	@Autowired
	OfferService offers;

	@Autowired
	CompletionService completion;

	@Autowired
	AppointmentService appointments;

	@Autowired
	ApplicationEvents events;

	private final UUID seller = UUID.randomUUID();

	private final UUID buyer = UUID.randomUUID();

	@BeforeEach
	void permissiveUpstream() {
		allowEverything();
	}

	@Nested
	@DisplayName("UC-SY-02 expiry")
	class Expiry {

		@Test
		@DisplayName("an offer is EXPIRED at 48 h with OfferExpired; a second run changes nothing")
		void offerExpires() {
			Transaction offer = offers.offer(buyer, activeListing(seller), 1_000, null, null);
			Instant due = offer.getCreatedAt().plus(Duration.ofHours(48));

			jobs.expireAt(due.minusSeconds(1));
			assertThat(transactionStatus(offer.getId())).isEqualTo("OFFERED");
			jobs.expireAt(due);
			jobs.expireAt(due.plusSeconds(1));

			assertThat(transactionStatus(offer.getId())).isEqualTo("EXPIRED");
			assertThat(historyRows(offer.getId(), "EXPIRE")).isOne();
			assertThat(events.stream(OfferExpired.class).filter(e -> e.transactionId().equals(offer.getId())))
				.hasSize(1);
		}

		@Test
		@DisplayName("an ACCEPTED transaction without a confirmation is EXPIRED after 7 days and the listing ACTIVE")
		void acceptedExpires() {
			Transaction accepted = acceptedOffer();

			jobs.expireAt(accepted.getAcceptedAt().plus(Duration.ofDays(7)));

			assertThat(transactionStatus(accepted.getId())).isEqualTo("EXPIRED");
			assertThat(listingStatus(accepted.getListingId())).isEqualTo("ACTIVE");
			assertThat(events.stream(TransactionExpired.class).filter(e -> e.transactionId().equals(accepted.getId())))
				.hasSize(1);
		}

		@Test
		@DisplayName("with the money held it is CANCELLED so Payment refunds it")
		void moneyHeld() {
			Transaction accepted = acceptedOffer();
			jdbc.sql("UPDATE transactions SET payment_status = 'SUCCEEDED_HELD' WHERE id = :id")
				.param("id", accepted.getId())
				.update();

			jobs.expireAt(accepted.getAcceptedAt().plus(Duration.ofDays(7)));

			assertThat(transactionStatus(accepted.getId())).isEqualTo("CANCELLED");
		}

		@Test
		@DisplayName("FR-TX-09: a held transaction never expires")
		void heldNeverExpires() {
			Transaction accepted = acceptedOffer();
			jdbc.sql("UPDATE transactions SET on_hold = true, hold_started_at = now() WHERE id = :id")
				.param("id", accepted.getId())
				.update();

			jobs.expireAt(accepted.getAcceptedAt().plus(Duration.ofDays(30)));

			assertThat(transactionStatus(accepted.getId())).isEqualTo("ACCEPTED");
		}

	}

	@Test
	@DisplayName("UC-SY-03: one confirmation and 72 h complete it with auto_confirmed; listing SOLD; once")
	void autoComplete() {
		Transaction accepted = acceptedOffer();
		Transaction confirmed = completion.confirm(seller, TradeRole.SELLER, accepted.getId(), null, null);
		Instant due = confirmed.getAutoCompleteAt();

		jobs.autoCompleteAt(due.minusSeconds(1));
		assertThat(transactionStatus(accepted.getId())).isEqualTo("ACCEPTED");
		jobs.autoCompleteAt(due);
		jobs.autoCompleteAt(due.plus(Duration.ofMinutes(5)));

		assertThat(transactionStatus(accepted.getId())).isEqualTo("COMPLETED");
		assertThat(listingStatus(accepted.getListingId())).isEqualTo("SOLD");
		assertThat(events.stream(TransactionCompleted.class).filter(e -> e.transactionId().equals(accepted.getId())))
			.singleElement()
			.satisfies(e -> assertThat(e.autoConfirmed()).isTrue());
	}

	@Nested
	@DisplayName("appointments (UC-TX-06, UC-SY-06, UC-TX-10)")
	class Appointments {

		@Test
		@DisplayName("C-15: replacing a confirmed meeting requires a fresh confirmation from the other party")
		void proposeRescheduleConfirm() {
			Transaction accepted = acceptedOffer();
			Instant tomorrow = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.SECONDS);

			Appointment first = appointments.propose(buyer, accepted.getId(),
					new MeetingPlan(tomorrow, "Cổng chính", new GeoPoint(10.78, 106.69), null));
			Appointment second = appointments.propose(seller, accepted.getId(),
					new MeetingPlan(tomorrow.plus(Duration.ofHours(2)), "Quán cà phê", null, "Gần trường"));
			appointments.confirm(buyer, second.getId());

			assertThat(appointmentStatus(first.getId())).isEqualTo("SUPERSEDED");
			assertThat(appointmentStatus(second.getId())).isEqualTo("CONFIRMED");
			assertCode(() -> appointments.confirm(UUID.randomUUID(), second.getId()), "APPOINTMENT_NOT_FOUND");

			Appointment third = appointments.propose(buyer, accepted.getId(),
					new MeetingPlan(tomorrow.plus(Duration.ofHours(3)), "Thư viện", null, null));
			assertThat(appointmentStatus(second.getId())).isEqualTo("SUPERSEDED");
			assertThat(jdbc.sql("SELECT superseded_by FROM appointments WHERE id = :id")
				.param("id", second.getId())
				.query(UUID.class)
				.single()).isEqualTo(third.getId());
			assertThat(appointmentStatus(third.getId())).isEqualTo("PROPOSED");
			assertCode(() -> appointments.confirm(buyer, second.getId()), "INVALID_APPOINTMENT_STATE");
			appointments.confirm(seller, third.getId());
			assertThat(appointmentStatus(third.getId())).isEqualTo("CONFIRMED");
		}

		@Test
		@DisplayName("UC-SY-06: one reminder 60 minutes before a CONFIRMED meeting")
		void reminder() {
			Transaction accepted = acceptedOffer();
			Instant meetAt = Instant.now().plus(Duration.ofDays(2)).truncatedTo(ChronoUnit.SECONDS);
			Appointment meeting = appointments.propose(buyer, accepted.getId(),
					new MeetingPlan(meetAt, "Cổng chính", null, null));
			appointments.confirm(seller, meeting.getId());

			jobs.remindAt(meetAt.minus(Duration.ofMinutes(61)));
			jobs.remindAt(meetAt.minus(Duration.ofMinutes(60)));
			jobs.remindAt(meetAt.minus(Duration.ofMinutes(55)));

			assertThat(
					events.stream(AppointmentReminderDue.class).filter(e -> e.appointmentId().equals(meeting.getId())))
				.hasSize(1);
		}

		@Test
		@DisplayName("FR-TX-11: an uncontested no-show is confirmed once after 48 h; a contested one holds the transaction")
		void noShow() {
			Transaction uncontested = acceptedOffer();
			Transaction contested = acceptedOffer();
			Appointment first = confirmedMeetingInThePast(uncontested);
			Appointment second = confirmedMeetingInThePast(contested);

			Appointment reported = appointments.reportNoShow(buyer, first.getId());
			appointments.reportNoShow(buyer, second.getId());
			appointments.contestNoShow(seller, second.getId());
			jobs.confirmNoShowsAt(reported.getContestDeadlineAt());
			jobs.confirmNoShowsAt(reported.getContestDeadlineAt().plusSeconds(60));

			assertThat(appointmentStatus(first.getId())).isEqualTo("NO_SHOW_CONFIRMED");
			assertThat(events.stream(NoShowConfirmed.class).filter(e -> e.appointmentId().equals(first.getId())))
				.singleElement()
				.satisfies(e -> assertThat(e.reportedUserId()).isEqualTo(seller));
			assertThat(appointmentStatus(second.getId())).isEqualTo("DISPUTED");
			assertThat(jdbc.sql("SELECT on_hold FROM transactions WHERE id = :id")
				.param("id", contested.getId())
				.query(Boolean.class)
				.single()).isTrue();
		}

		private Appointment confirmedMeetingInThePast(Transaction transaction) {
			Appointment meeting = appointments.propose(buyer, transaction.getId(),
					new MeetingPlan(Instant.now().plus(Duration.ofHours(1)), "Cổng chính", null, null));
			appointments.confirm(seller, meeting.getId());
			jdbc.sql("UPDATE appointments SET meet_at = now() - INTERVAL '2 hours' WHERE id = :id")
				.param("id", meeting.getId())
				.update();
			return meeting;
		}

	}

	private String appointmentStatus(UUID id) {
		return jdbc.sql("SELECT status FROM appointments WHERE id = :id").param("id", id).query(String.class).single();
	}

	private Transaction acceptedOffer() {
		UUID listing = activeListing(seller);
		Transaction offer = offers.offer(buyer, listing, 450_000, null, null);
		return offers.accept(seller, offer.getId(), null, null);
	}

}
